package me.lingci.lib.dm.view.util

import me.lingci.lib.base.util.Log
import me.lingci.lib.base.util.createNew
import me.lingci.lib.base.util.decodeDm
import me.lingci.lib.base.util.encodeDm
import me.lingci.lib.base.util.notExists
import me.lingci.lib.base.util.replaceDm
import me.lingci.lib.dm.view.common.DmInitializer
import me.lingci.lib.dm.view.entity.xml.DmData
import me.lingci.lib.dm.view.entity.xml.DmItem
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStreamWriter
import java.io.StringReader
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min
import kotlin.streams.asSequence

object XmlConverter {

    private const val XML_HEADER = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"

    @Volatile
    var parseMode: XmlParseMode = XmlParseMode.LENIENT

    @JvmOverloads
    fun fromXmlStr(
        xmlStr: String,
        mode: XmlParseMode = parseMode,
        requireComplete: Boolean = false,
    ): DmData {
        val xml = DanmakuXmlSanitizer.prepare(xmlStr, mode)
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(xml))
        }
        return processFromXml(parser, requireComplete)
    }

    @JvmOverloads
    fun fromXmlFile(path: String, mode: XmlParseMode = parseMode): DmData {
        return fromXmlFile(File(path), mode)
    }

    @JvmOverloads
    fun fromXmlFile(file: File, mode: XmlParseMode = parseMode): DmData {
        if (file.notExists() || file.canRead().not()) {
            return DmData()
        }
        return fromXmlInput(file.inputStream(), mode)
    }

    @JvmOverloads
    fun fromXmlInput(
        inputStream: InputStream,
        mode: XmlParseMode = parseMode,
        requireComplete: Boolean = false,
    ): DmData = inputStream.use { stream ->
        if (mode == XmlParseMode.STRICT) {
            val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
                setInput(stream, null)
            }
            processFromXml(parser, requireComplete)
        } else {
            fromXmlStr(decodeXml(stream.readBytes()), mode, requireComplete)
        }
    }

    private fun decodeXml(bytes: ByteArray): String {
        val charset = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> StandardCharsets.UTF_8
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() -> StandardCharsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() -> StandardCharsets.UTF_16BE
            bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == '<'.code.toByte() &&
                bytes[2] == 0.toByte() -> StandardCharsets.UTF_16BE
            bytes.size >= 4 && bytes[0] == '<'.code.toByte() && bytes[1] == 0.toByte() &&
                bytes[2] == '?'.code.toByte() -> StandardCharsets.UTF_16LE
            else -> StandardCharsets.UTF_8
        }
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    private fun processFromXml(parser: XmlPullParser, failOnError: Boolean): DmData {
        val data = DmData()
        val list = mutableListOf<DmItem>()
        val content = StringBuilder()
        var style = ""
        var extend: String? = ""
        var depth = 0
        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.orEmpty().lowercase()
                        if (depth > 0) {
                            depth++
                        } else {
                            when (tag) {
                                DmInitializer.DANMAKU_TAG_D -> {
                                    style = attribute(parser, DmInitializer.DANMAKU_ATTR_P).orEmpty()
                                    extend = attribute(parser, DmInitializer.DANMAKU_ATTR_S)
                                    content.setLength(0)
                                    depth = 1
                                }

                                DmInitializer.DANMAKU_TAG_CHAT_SERVER, "server" ->
                                    data.chatServer = readText(parser)
                                DmInitializer.DANMAKU_TAG_CHATID, "id" ->
                                    data.chatId = readText(parser)
                                DmInitializer.DANMAKU_TAG_MISSION ->
                                    data.mission = readText(parser)
                                DmInitializer.DANMAKU_TAG_MAXLIMIT ->
                                    data.maxLimit = readText(parser)
                                DmInitializer.DANMAKU_TAG_MAXCOUNT ->
                                    data.maxCount = readText(parser).toIntOrNull() ?: 0
                                DmInitializer.DANMAKU_TAG_SOURCE ->
                                    data.source = readText(parser)
                            }
                        }
                    }

                    XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                        if (depth > 0) {
                            content.append(parser.text.orEmpty())
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (depth > 0) {
                            depth--
                            if (depth == 0) {
                                if (style.isNotBlank()) {
                                    list.add(
                                        DmItem(
                                            content = content.toString().trim { it <= ' ' }.decodeDm(),
                                            style = style,
                                            extend = extend,
                                        )
                                    )
                                }
                                style = ""
                                extend = ""
                                content.setLength(0)
                            }
                        }
                    }
                }
                event = parser.next()
            }
            check(depth == 0) { "Unclosed danmaku tag" }
        } catch (e: Exception) {
            Log.d(this, "from xml failed", e)
            if (failOnError) throw e
        }
        data.list = list
        return data
    }

    private fun readText(parser: XmlPullParser): String {
        return parser.nextText().orEmpty().trim { it <= ' ' }
    }

    private fun attribute(parser: XmlPullParser, name: String): String? {
        for (index in 0 until parser.attributeCount) {
            if (parser.getAttributeName(index).equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(index)
            }
        }
        return null
    }

    @JvmOverloads
    fun getMinMaxSendTime(path: String, mode: XmlParseMode = parseMode): Triple<Long, Long, Int> {
        val list = fromXmlFile(path, mode).list
        var minSend = 0L
        var maxSend = 0L
        list.forEachIndexed { index, item ->
            val sendTime = item.style.split(',').getOrNull(4)?.toLongOrNull() ?: 0L
            if (index == 0) {
                minSend = sendTime
            }
            minSend = min(minSend, sendTime)
            maxSend = max(maxSend, sendTime)
        }
        if (minSend > Int.MAX_VALUE) minSend /= 1000
        if (maxSend > Int.MAX_VALUE) maxSend /= 1000
        return Triple(minSend, maxSend, list.size)
    }

    fun writeXml(data: DmData, file: File): Boolean {
        try {
            // 创建解析器工厂并配置
            val factory = XmlPullParserFactory.newInstance().apply {
                isNamespaceAware = true
            }
            file.createNew()
            file.outputStream().use { stream ->
                // 配置XML序列化器
                val serializer = factory.newSerializer().apply {
                    setOutput(OutputStreamWriter(stream, StandardCharsets.UTF_8))
                    startDocument(StandardCharsets.UTF_8.name().lowercase(), null)
                }
                // 根节点
                serializer.text("\n")
                serializer.startTag(null, DmInitializer.DANMAKU_TAG_I)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_CHAT_SERVER)
                serializer.text(data.chatServer)
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_CHAT_SERVER)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_CHATID)
                serializer.text(data.chatId)
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_CHATID)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_MISSION)
                serializer.text(data.mission)
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_MISSION)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_MAXLIMIT)
                serializer.text(data.maxLimit)
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_MAXLIMIT)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_MAXCOUNT)
                serializer.text("${data.maxCount}")
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_MAXCOUNT)
                serializer.text("\n\t")

                serializer.startTag(null, DmInitializer.DANMAKU_TAG_SOURCE)
                serializer.text(data.source)
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_SOURCE)
                serializer.text("\n")

                data.list.forEach { item ->
                    // 开始当前节点
                    serializer.text("\t")
                    serializer.startTag(null, DmInitializer.DANMAKU_TAG_D)
                    // p
                    serializer.attribute(null, DmInitializer.DANMAKU_ATTR_P, item.style)
                    // s
                    if (item.extendStyle.isNotBlank()) {
                        serializer.attribute(
                            null, DmInitializer.DANMAKU_ATTR_S, item.extendStyle
                        )
                    }
                    // 弹幕内容
                    try {
                        serializer.text(item.content.replaceDm())
                    } catch (e: Exception) {
                        Log.d(this, "InvalidChars", item.content, e.message)
                    }
                    // 结束当前节点
                    serializer.endTag(null, DmInitializer.DANMAKU_TAG_D)
                    serializer.text("\n")
                }

                // 完成文档
                serializer.endTag(null, DmInitializer.DANMAKU_TAG_I)
                serializer.endDocument()
            }
            return true
        } catch (e: Exception) {
            Log.d(this, "写入弹幕失败", file.name, e)
            file.delete()
            return false
        }
    }

    fun toXml(data: DmData): String {
        return """
$XML_HEADER
<i>
<chatserver>${data.chatServer}</chatserver>
<chatid>${data.chatId}</chatid>
<mission>${data.mission}</mission>
<maxlimit>${data.maxLimit}</maxlimit>
<maxcount>${data.maxCount}</maxcount>
<source>${data.source}</source>
${
            data.list.stream()
                .map { item ->
                    if (item.extendStyle.isNotBlank()) {
                        "<d p=\"${item.style}\" s=\"${item.extendStyle}\">${item.content.encodeDm()}</d>"
                    } else {
                        "<d p=\"${item.style}\">${item.content.encodeDm()}</d>"
                    }
                }
                .asSequence().joinToString("\n")
        }
</i>
        """.trimIndent()
    }

}