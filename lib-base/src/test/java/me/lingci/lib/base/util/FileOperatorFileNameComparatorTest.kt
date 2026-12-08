package me.lingci.lib.base.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.sign

/**
 * fileNameComparator 排序合同验证，用例对应 docs/fix-plan-crash-analysis.md B.6。
 * 目标：排序不抛 "Comparison method violates its general contract!"，且结果稳定、确定。
 */
class FileOperatorFileNameComparatorTest {

    private val comparator = FileOperator.fileNameComparator()

    private fun sort(names: List<String>): List<String> =
        names.map { File(it) }.sortedWith(comparator).map { it.name }

    /** 用例 1：数字/前导零/大小写混合，排序不抛异常且结果确定 */
    @Test
    fun mixedDigitsLeadingZerosAndCase() {
        val names = listOf("1", "02", "10", "2", "1a", "1A", "a1", "a01", "a2", "a10")
        val expected = sort(names)
        assertEquals(expected, sort(names))
        // 自然序：数值上 1 < 2 < 10
        assertTrue(expected.indexOf("1") < expected.indexOf("2"))
        assertTrue(expected.indexOf("2") < expected.indexOf("10"))
    }

    /** 用例 2：Long 边界数字按数值序 */
    @Test
    fun longBoundaryNumbers() {
        val names = listOf(
            "9223372036854775807",
            "9223372036854775808",
            "9223372036854775809"
        )
        assertEquals(
            listOf("9223372036854775807", "9223372036854775808", "9223372036854775809"),
            sort(names)
        )
    }

    /** 用例 3：超 Long 数字按数值序（旧实现回退字符串序会得 "1" < "999..." < "1000..." 之外的结果） */
    @Test
    fun beyondLongNumbers() {
        val names = listOf("99999999999999999999", "100000000000000000000", "1")
        assertEquals(listOf("1", "99999999999999999999", "100000000000000000000"), sort(names))
    }

    /** 用例 4：中文 + 繁简 + 数字 */
    @Test
    fun chineseWithNumbers() {
        val names = listOf("视频1", "视频2", "视频10", "視頻1", "视频01")
        val result = sort(names)
        assertEquals(names.size, result.size)
        // 自然序：数值上 1 < 2 < 10；"视频01" 与 "视频1" 数值相等，顺序确定即可
        assertTrue(result.indexOf("视频2") < result.indexOf("视频10"))
    }

    /** 用例 5：前缀关系，短名在前 */
    @Test
    fun prefixRelations() {
        assertEquals(
            listOf("a", "a1", "a1a", "a1b", "a2"),
            sort(listOf("a1b", "a", "a2", "a1a", "a1"))
        )
    }

    /** 用例 6：稳定性——同一列表排序 100 次结果完全一致 */
    @Test
    fun sortIsStableAcrossRepeatedRuns() {
        val names = listOf(
            "1", "02", "10", "2", "1a", "1A", "a1", "a01", "a2", "a10",
            "视频1", "视频2", "视频10", "視頻1", "视频01",
            "9223372036854775808", "99999999999999999999", "a", "a1", "a1a", "a1b", "a2"
        )
        val expected = sort(names)
        repeat(100) {
            assertEquals(expected, sort(names))
        }
    }

    /** 用例 7：排序合同——随机集合上校验反对称性、传递性，且全量排序不抛合同违反异常 */
    @Test
    fun satisfiesSortContractOnRandomNames() {
        val random = Random(42) // 固定种子，保证可复现
        val alphabet = listOf(
            "a", "A", "b", "B", "1", "2", "10", "02", "9", "视频", "視頻", "-", "_",
            "99999999999999999999"
        )
        val names = MutableList(200) {
            buildString {
                repeat(random.nextInt(5) + 1) {
                    append(alphabet[random.nextInt(alphabet.size)])
                }
            }
        }
        val files = names.map { File(it) }

        // 全量排序不抛 IllegalArgumentException（TimSort 合同校验）
        files.sortedWith(comparator)

        // 反对称性：sgn(cmp(a,b)) == -sgn(cmp(b,a))
        for (i in files.indices) {
            for (j in i + 1 until files.size) {
                val forward = comparator.compare(files[i], files[j])
                val backward = comparator.compare(files[j], files[i])
                assertEquals(
                    "反对称性违反: \"${names[i]}\" vs \"${names[j]}\"",
                    forward.sign, -backward.sign
                )
            }
        }

        // 传递性：随机抽样三元组，若 a<=b 且 b<=c 则 a<=c
        repeat(20000) {
            val a = files[random.nextInt(files.size)]
            val b = files[random.nextInt(files.size)]
            val c = files[random.nextInt(files.size)]
            if (comparator.compare(a, b) <= 0 && comparator.compare(b, c) <= 0) {
                assertTrue(
                    "传递性违反: \"${a.name}\" <= \"${b.name}\" <= \"${c.name}\" 但 \"${a.name}\" > \"${c.name}\"",
                    comparator.compare(a, c) <= 0
                )
            }
        }
    }

    /** 相同文件名必须判等（自反性） */
    @Test
    fun equalNamesCompareZero() {
        assertEquals(0, comparator.compare(File("视频1.mp4"), File("视频1.mp4")))
        assertEquals(0, comparator.compare(File(""), File("")))
    }
}
