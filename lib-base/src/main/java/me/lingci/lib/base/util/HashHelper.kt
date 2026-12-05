package me.lingci.lib.base.util

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * 大文件快速比对工具。
 *
 * 设计目标：
 * - 大文件不读全量：按文件大小选取若干等距采样块，只读固定字节做 MD5；
 * - 采样哈希把文件大小混入摘要，避免“采样块相同但大小不同”的误判；
 * - 小于 1MB 直接全量 MD5，既快又准；
 * - 输出固定 32 位小写 hex，与原实现逐字符一致，便于后续落库或建索引。
 *
 * 注意：采样哈希是“快速身份”，不是严格内容相等的证明。两个大文件若只在未采样区域
 * 不同，仍可能得到相同结果；需要严格相等时用 [getFullHash]、[isSameFileExact]。
 */
object HashHelper {

    private const val SMALL_FILE_LIMIT = 1L * 1024 * 1024

    /** 全量哈希的读缓冲：64KB 减少 read 系统调用，大文件比 8KB 更快。 */
    private const val FULL_HASH_BUFFER_SIZE = 64 * 1024

    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    /** MessageDigest 非线程安全，按线程复用，避免每次调用都走 provider 查找与对象分配。 */
    private val MD5_DIGEST = object : ThreadLocal<MessageDigest>() {
        override fun initialValue(): MessageDigest = MessageDigest.getInstance("MD5")
    }

    // ---- 快速采样哈希 ----

    fun getDynamicHash(filePath: String): String? = getDynamicHash(File(filePath))

    /**
     * 获取文件的动态采样标识。
     *
     * 采样策略（与原实现完全一致，保证同一文件输出不变）：
     * - `< 1MB`：全量 MD5；
     * - `< 100MB`：3 点 × 32KB；
     * - `< 1GB`：5 点 × 64KB；
     * - `>= 1GB`：7 点 × 128KB。
     *
     * 采样点均匀覆盖文件头、中间与尾部；最后把文件大小以十进制字符串混入摘要。
     *
     * @return 32 位小写 hex；文件不存在、不是普通文件、为空或读取失败时返回 null。
     */
    fun getDynamicHash(file: File): String? {
        if (!file.isFile) return null
        val fileSize = file.length()
        if (fileSize <= 0L) return null
        if (fileSize < SMALL_FILE_LIMIT) {
            return getFullHash(file)
        }

        val (chunkSize, pointCount) = samplePlan(fileSize)
        return try {
            val digest = acquireDigest()
            RandomAccessFile(file, "r").use { raf ->
                val buffer = ByteArray(chunkSize)
                for (i in 0 until pointCount) {
                    val pos = (fileSize - chunkSize) * i / (pointCount - 1)
                    raf.seek(pos)
                    val readBytes = raf.read(buffer)
                    if (readBytes > 0) {
                        digest.update(buffer, 0, readBytes)
                    }
                }
            }
            // 与原实现保持一致：大小用十进制字符串混入，不能改成二进制编码，否则历史哈希会变。
            digest.update(fileSize.toString().toByteArray(Charsets.UTF_8))
            toHex(digest.digest())
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun samplePlan(fileSize: Long): Pair<Int, Int> = when {
        fileSize < 100L * 1024 * 1024 -> 32 * 1024 to 3
        fileSize < 1024L * 1024 * 1024 -> 64 * 1024 to 5
        else -> 128 * 1024 to 7
    }

    // ---- 全量哈希 ----

    fun getFullHash(filePath: String): String? = getFullHash(File(filePath))

    /**
     * 全量 MD5（严格内容相等校验）。
     *
     * 大文件会完整读取，1GB 文件按 300MB/s 估算约 3–4 秒，只适合在需要确认“完全一样”
     * 时使用；批量查重请先用 [isSameFileBySample] 或文件大小做预筛。
     *
     * @return 32 位小写 hex；文件不存在、不是普通文件或读取失败时返回 null。
     */
    fun getFullHash(file: File): String? {
        if (!file.isFile) return null
        return try {
            val digest = acquireDigest()
            // 小文件不必分配 64KB，避免批量扫描小文件时的 GC 压力
            val bufferSize = minOf(FULL_HASH_BUFFER_SIZE.toLong(), maxOf(file.length(), 1L)).toInt()
            FileInputStream(file).use { input ->
                val buffer = ByteArray(bufferSize)
                var readBytes = input.read(buffer)
                while (readBytes != -1) {
                    if (readBytes > 0) {
                        digest.update(buffer, 0, readBytes)
                    }
                    readBytes = input.read(buffer)
                }
            }
            toHex(digest.digest())
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // ---- 文件比对 ----

    /**
     * 快速比对：先比文件大小（不同直接 false，绝大多数文件在此结束），
     * 再逐字节比较采样块（不是比较两个哈希，遇到第一个差异就返回）。
     * 适合批量预筛。
     *
     * 返回 true 表示“大小相同且采样区域内容相同”，仍可能存在未采样区域不同导致的漏判；
     * 需要严格结论请用 [isSameFileExact]。
     */
    fun isSameFileBySample(aPath: String, bPath: String): Boolean =
        isSameFileBySample(File(aPath), File(bPath))

    fun isSameFileBySample(a: File, b: File): Boolean = compare(a, b, exact = false)

    /**
     * 严格比对：先比文件大小，再逐字节比较全量内容。适合确认重复文件、去重落库前的最终校验。
     */
    fun isSameFileExact(aPath: String, bPath: String): Boolean =
        isSameFileExact(File(aPath), File(bPath))

    fun isSameFileExact(a: File, b: File): Boolean = compare(a, b, exact = true)

    private fun compare(a: File, b: File, exact: Boolean): Boolean {
        if (!a.isFile || !b.isFile) return false
        // 同一路径直接判定，省掉两次读取
        if (a.absolutePath == b.absolutePath) return true

        val size = a.length()
        if (size != b.length()) return false
        // 空文件没有采样指纹（getDynamicHash 返回 null），按“都为空即相同”处理
        if (size == 0L) return true

        return try {
            if (exact) {
                contentEquals(a, b, size)
            } else {
                sampledContentEquals(a, b, size)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    /** 全量逐字节比较；相同大小下返回 true 即内容完全一致。 */
    private fun contentEquals(a: File, b: File, size: Long): Boolean {
        val bufferSize = minOf(FULL_HASH_BUFFER_SIZE.toLong(), maxOf(size, 1L)).toInt()
        FileInputStream(a).use { inputA ->
            FileInputStream(b).use { inputB ->
                val bufferA = ByteArray(bufferSize)
                val bufferB = ByteArray(bufferSize)
                while (true) {
                    val readA = readFully(inputA, bufferA)
                    val readB = readFully(inputB, bufferB)
                    if (readA != readB) return false
                    if (readA == 0) return true
                    for (i in 0 until readA) {
                        if (bufferA[i] != bufferB[i]) return false
                    }
                }
            }
        }
    }

    /** 只比较采样块；<1MB 退化为全量比较，与 getDynamicHash 的策略保持一致。 */
    private fun sampledContentEquals(a: File, b: File, size: Long): Boolean {
        if (size < SMALL_FILE_LIMIT) {
            return contentEquals(a, b, size)
        }
        val (chunkSize, pointCount) = samplePlan(size)
        RandomAccessFile(a, "r").use { rafA ->
            RandomAccessFile(b, "r").use { rafB ->
                val bufferA = ByteArray(chunkSize)
                val bufferB = ByteArray(chunkSize)
                for (i in 0 until pointCount) {
                    val pos = (size - chunkSize) * i / (pointCount - 1)
                    rafA.seek(pos)
                    rafB.seek(pos)
                    // readFully 保证读满一个采样块；文件被截断时会抛 EOFException，由 compare 兜底
                    rafA.readFully(bufferA)
                    rafB.readFully(bufferB)
                    if (!bufferA.contentEquals(bufferB)) return false
                }
            }
        }
        return true
    }

    /** 读满 buffer 或到达 EOF，返回实际读取字节数。 */
    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size) {
            val readBytes = input.read(buffer, offset, buffer.size - offset)
            if (readBytes == -1) break
            offset += readBytes
        }
        return offset
    }

    // ---- 内部工具 ----

    private fun acquireDigest(): MessageDigest = MD5_DIGEST.get()!!.apply { reset() }

    private fun toHex(bytes: ByteArray): String {
        val hex = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            hex[i * 2] = HEX_CHARS[value ushr 4]
            hex[i * 2 + 1] = HEX_CHARS[value and 0x0F]
        }
        return String(hex)
    }
}
