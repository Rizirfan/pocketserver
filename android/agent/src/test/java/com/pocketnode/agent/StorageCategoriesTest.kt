package com.pocketnode.agent

import com.pocketnode.agent.server.StorageCategories
import org.junit.Assert.assertEquals
import org.junit.Test

class StorageCategoriesTest {

    @Test
    fun imagesByMimeAndExtension() {
        assertEquals("Images", StorageCategories.categoryFor("image/jpeg", "photo.jpg"))
        assertEquals("Images", StorageCategories.categoryFor("application/octet-stream", "pic.PNG"))
        assertEquals("Images", StorageCategories.categoryFor(null, "scan.heic"))
    }

    @Test
    fun videosByMimeAndExtension() {
        assertEquals("Videos", StorageCategories.categoryFor("video/mp4", "clip.mp4"))
        assertEquals("Videos", StorageCategories.categoryFor("application/octet-stream", "movie.mkv"))
    }

    @Test
    fun documentsByMimeAndExtension() {
        assertEquals("Documents", StorageCategories.categoryFor("application/pdf", "report.pdf"))
        assertEquals(
            "Documents",
            StorageCategories.categoryFor("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "letter.docx"),
        )
        assertEquals("Documents", StorageCategories.categoryFor("text/plain", "notes.txt"))
        assertEquals("Documents", StorageCategories.categoryFor(null, "sheet.xlsx"))
    }

    @Test
    fun audioByMimeAndExtension() {
        assertEquals("Audio", StorageCategories.categoryFor("audio/mpeg", "song.mp3"))
        assertEquals("Audio", StorageCategories.categoryFor("audio/mp4", "voice.m4a"))
        assertEquals("Audio", StorageCategories.categoryFor("application/octet-stream", "track.FLAC"))
        assertEquals("Audio", StorageCategories.categoryFor(null, "memo.opus"))
    }

    @Test
    fun everythingElseIsOthers() {
        assertEquals("Others", StorageCategories.categoryFor("application/zip", "backup.zip"))
        assertEquals("Others", StorageCategories.categoryFor(null, "data.bin"))
    }
}
