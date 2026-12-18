package com.bumustudios.dualcam

import com.bumustudios.dualcam.camera.Naming
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NamingTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val t = 1_700_000_000_000L // 2023-11-14 22:13:20 UTC

    @Test fun photoAndVideoNames() {
        assertEquals("IMG_Duovue_20231114_221320.jpg", Naming.photoName(t, utc))
        assertEquals("VID_Duovue_20231114_221320.mp4", Naming.videoName(t, utc))
    }

    @Test fun collisionSuffixGoesBeforeTheExtension() {
        assertEquals("a.jpg", Naming.withCollisionSuffix("a.jpg", 0))
        assertEquals("a (2).jpg", Naming.withCollisionSuffix("a.jpg", 2))
        assertEquals("noext (1)", Naming.withCollisionSuffix("noext", 1))
    }

    @Test fun foldersAreTheGalleryFolders() {
        assertEquals("Pictures/Duovue", Naming.PICTURES_DIR); assertEquals("Movies/Duovue", Naming.MOVIES_DIR)
    }

    @Test fun recognisesOurPaths() {
        assertTrue(Naming.isOurs("Pictures/Duovue/")); assertTrue(Naming.isOurs("/storage/emulated/0/Movies/Duovue/x.mp4"))
        assertFalse(Naming.isOurs("Pictures/Other/")); assertFalse(Naming.isOurs(null))
    }
}
