package me.lingci.dy.player.ui.compose.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserBatchRenameTest {

    @Test
    fun placeholderFormats_withWidthAndWithoutWidth() {
        assertEquals("视频1", applyRenameTemplate("视频%d", 1))
        assertEquals("视频_02", applyRenameTemplate("视频_%02d", 2))
        assertEquals("视频_003", applyRenameTemplate("视频_%03d", 3))
        assertEquals("1-1", applyRenameTemplate("%d-%d", 1))
    }

    @Test
    fun noPlaceholder_appendsIndexDirectly() {
        assertEquals("视频1", applyRenameTemplate("视频", 1))
        assertEquals("视频_2", applyRenameTemplate("视频_", 2))
    }

    @Test
    fun buildName_preservesOriginalExtension() {
        assertEquals("视频_01.mp4", buildRenamedFileName("a.mp4", "视频_%02d", 1))
        assertEquals("视频1.mkv", buildRenamedFileName("b.mkv", "视频", 1))
        assertEquals("视频1", buildRenamedFileName("noext", "视频", 1))
    }

    @Test
    fun plan_generatesTargetsInOrder() {
        val plan = planBatchRename(
            selected = listOf("/v/a.mp4" to "a.mp4", "/v/b.mp4" to "b.mp4"),
            template = "视频_%d",
            existingNames = listOf("a.mp4", "b.mp4", "other.mp4")
        )
        assertTrue(plan is RenamePlan.Ready)
        val targets = (plan as RenamePlan.Ready).targets
        assertEquals("/v/a.mp4", targets[0].path)
        assertEquals("视频_1.mp4", targets[0].newName)
        assertEquals("视频_2.mp4", targets[1].newName)
    }

    @Test
    fun plan_rejectsBlankAndIllegalTemplate() {
        assertEquals(
            RenameError.BlankTemplate,
            (planBatchRename(listOf("/v/a.mp4" to "a.mp4"), "   ", listOf("a.mp4")) as RenamePlan.Invalid).error
        )
        assertEquals(
            RenameError.IllegalCharacter,
            (planBatchRename(listOf("/v/a.mp4" to "a.mp4"), "bad/name", listOf("a.mp4")) as RenamePlan.Invalid).error
        )
    }

    @Test
    fun plan_rejectsExistingAndDuplicateTargets() {
        assertTrue(
            planBatchRename(
                listOf("/v/a.mp4" to "a.mp4"),
                "other",
                listOf("a.mp4", "other1.mp4")
            ) is RenamePlan.Invalid
        )
    }

    @Test
    fun plan_allowsUnchangedName() {
        val plan = planBatchRename(
            listOf("/v/a.mp4" to "a.mp4"),
            "a",
            listOf("a.mp4")
        )
        assertTrue(plan is RenamePlan.Ready)
    }

    @Test
    fun urlNormalize_andPathJoin() {
        assertEquals("/storage/a.mp4", normalizeVideoUrl("file:///storage/a.mp4"))
        assertEquals("/storage/a.mp4", normalizeVideoUrl("/storage/a.mp4"))
        assertEquals("/根/视频.mp4", joinStoragePath("/根/", "视频.mp4"))
        assertEquals("/视频.mp4", joinStoragePath("/", "视频.mp4"))
        assertEquals(
            "/storage/emulated/0/Download/dyverify_tmp/fav_1.mp4",
            renamedStoragePath("/storage/emulated/0/Download/dyverify_tmp/vid_01.mp4", "fav_1.mp4")
        )
        assertEquals("/fav_1.mp4", renamedStoragePath("/vid_01.mp4", "fav_1.mp4"))
        assertEquals(
            "dyverify_tmp",
            parentFolderName("/storage/emulated/0/Download/dyverify_tmp/a.mp4")
        )
        assertEquals("dyverify_adb_tmp", parentFolderName("dyverify_adb_tmp/t1.mp4"))
        assertEquals("", parentFolderName("/a.mp4"))
    }
}