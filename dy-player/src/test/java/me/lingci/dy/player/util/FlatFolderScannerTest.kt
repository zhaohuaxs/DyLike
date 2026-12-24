package me.lingci.dy.player.util

import kotlinx.coroutines.runBlocking
import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.util.FileOperator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FlatFolderScannerTest {

    @Test
    fun `local scan flattens nested folders in natural order`() {
        val root = Files.createTempDirectory("flat-scan").toFile()
        try {
            writeFile(root, "a.mp4")
            writeFile(root, "b.txt")
            writeFile(root, ".hidden.mp4")
            writeFile(root, ".hidden/x.mp4")
            writeFile(root, "s1/e01.mp4")
            writeFile(root, "s1/e02.MP4")
            writeFile(root, "s1/cover.jpg")
            writeFile(root, "s1/sub/deep.mp4")
            writeFile(root, "s2/e03.mp4")
            writeFile(root, "s10/e10.mp4")

            val files = FlatFolderScanner.collectLocalVideos(root, FileOperator.VIDEO_EXTENSIONS)
            val relativePaths = files.map { it.relativeTo(root).invariantSeparatorsPath }

            assertEquals(
                listOf(
                    "a.mp4",
                    "s1/e01.mp4",
                    "s1/e02.MP4",
                    "s1/sub/deep.mp4",
                    "s2/e03.mp4",
                    "s10/e10.mp4"
                ),
                relativePaths
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `local scan stops descending at max depth`() {
        val root = Files.createTempDirectory("flat-scan-depth").toFile()
        try {
            writeFile(root, "a.mp4")
            writeFile(root, "s1/e01.mp4")
            writeFile(root, "s1/sub/deep.mp4")

            val files = FlatFolderScanner.collectLocalVideos(
                root,
                FileOperator.VIDEO_EXTENSIONS,
                maxDepth = 1
            )
            val relativePaths = files.map { it.relativeTo(root).invariantSeparatorsPath }

            assertEquals(listOf("a.mp4", "s1/e01.mp4"), relativePaths)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `local scan returns empty for missing or file root`() {
        val temp = Files.createTempFile("flat-scan-file", ".mp4").toFile()
        try {
            assertTrue(FlatFolderScanner.collectLocalVideos(temp, FileOperator.VIDEO_EXTENSIONS).isEmpty())
            assertTrue(
                FlatFolderScanner.collectLocalVideos(
                    File(temp.parentFile, "missing-flat-scan-dir"),
                    FileOperator.VIDEO_EXTENSIONS
                ).isEmpty()
            )
        } finally {
            temp.delete()
        }
    }

    @Test
    fun `remote scan flattens nested folders and breaks cycles`() = runBlocking {
        val tree = mapOf(
            "/" to listOf(
                dir("s1", "/s1"),
                file("root.mp4", "/root.mp4"),
                dir(".hidden", "/.hidden"),
                FileEntity(name = "..", path = "/..", isFile = false, returnParent = true),
                dir("s2", "/s2")
            ),
            "/s1" to listOf(
                file("e01.mp4", "/s1/e01.mp4"),
                dir("sub", "/s1/sub"),
                file("note.txt", "/s1/note.txt")
            ),
            "/s1/sub" to listOf(
                file("deep.mp4", "/s1/sub/deep.mp4"),
                dir("loop", "/s1")
            ),
            "/.hidden" to listOf(file("secret.mp4", "/.hidden/secret.mp4")),
            "/s2" to listOf(dir("wide", "/s2/wide")),
            "/s2/wide" to listOf(file("e02.mp4", "/s2/wide/e02.mp4"))
        )

        val files = FlatFolderScanner.collectRemoteFiles("/") { path -> tree[path].orEmpty() }

        assertEquals(
            listOf(
                "/root.mp4",
                "/s1/e01.mp4",
                "/s1/sub/deep.mp4",
                "/s2/wide/e02.mp4"
            ),
            files.map { it.path }
        )
    }

    @Test
    fun `remote scan stops descending at max depth`() = runBlocking {
        val tree = mapOf(
            "/" to listOf(file("root.mp4", "/root.mp4"), dir("s1", "/s1")),
            "/s1" to listOf(file("e01.mp4", "/s1/e01.mp4"), dir("sub", "/s1/sub")),
            "/s1/sub" to listOf(file("deep.mp4", "/s1/sub/deep.mp4"))
        )

        val files = FlatFolderScanner.collectRemoteFiles("/", maxDepth = 1) { path ->
            tree[path].orEmpty()
        }

        assertEquals(listOf("/root.mp4", "/s1/e01.mp4"), files.map { it.path })
    }

    private fun writeFile(root: File, relativePath: String) {
        val file = File(root, relativePath)
        file.parentFile?.mkdirs()
        file.writeText("x")
    }

    private fun dir(name: String, path: String) = FileEntity(
        name = name,
        title = name,
        path = path,
        isFile = false
    )

    private fun file(name: String, path: String) = FileEntity(
        name = name,
        title = name,
        path = path,
        isFile = true
    )
}