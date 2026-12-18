package com.bumustudios.dualcam.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class StudioFilesTest {
    @Test fun partsOfOneRecordingShareTheKey() {
        assertEquals(StudioFiles.Parsed("VID_Duovue_20261214_101010", Part.COMPOSITE), StudioFiles.parse("VID_Duovue_20261214_101010.mp4"))
        assertEquals(StudioFiles.Parsed("VID_Duovue_20261214_101010", Part.BACK), StudioFiles.parse("VID_Duovue_20261214_101010_back.mp4"))
        assertEquals(StudioFiles.Parsed("VID_Duovue_20261214_101010", Part.FRONT), StudioFiles.parse("VID_Duovue_20261214_101010_front.mp4"))
    }

    @Test fun aCollisionNumberBelongsToTheSet() {
        val p = StudioFiles.parse("VID_Duovue_20261214_101010_front (1).mp4")
        assertEquals("VID_Duovue_20261214_101010 (1)", p.key)
        assertEquals(Part.FRONT, p.part)
        assertEquals("VID_Duovue_20261214_101010_back (1).mp4", StudioFiles.nameOf(p.key, Part.BACK))
        assertEquals("VID_Duovue_20261214_101010 (1).mp4", StudioFiles.nameOf(p.key, Part.COMPOSITE))
    }

    @Test fun nameOfIsTheInverseOfParse() {
        for (n in listOf("VID_Duovue_20261214_101010.mp4", "VID_Duovue_20261214_101010_back.mp4", "VID_Duovue_x_front (12).mp4")) {
            val p = StudioFiles.parse(n)
            assertEquals(n, StudioFiles.nameOf(p.key, p.part))
        }
    }

    @Test fun groupsNamesIntoRecordings() {
        val g = StudioFiles.group(listOf("VID_Duovue_A.mp4", "VID_Duovue_A_back.mp4", "VID_Duovue_A_front.mp4", "VID_Duovue_B_back.mp4", "IMG_Duovue_C.jpg"))
        assertEquals(setOf(Part.COMPOSITE, Part.BACK, Part.FRONT), g.getValue("VID_Duovue_A").keys)
        assertEquals(setOf(Part.BACK), g.getValue("VID_Duovue_B").keys)
        assertEquals(3, g.size)
    }

    @Test fun aNameWithoutAnExtensionStillParses() {
        assertEquals(StudioFiles.Parsed("clip", Part.BACK), StudioFiles.parse("clip_back"))
    }
}
