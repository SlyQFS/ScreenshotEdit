package org.avium.screenshotedit.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ScreenshotStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver = context.contentResolver
    private val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val ownedFixtures = mutableListOf<Uri>()
    private lateinit var existingCopies: Set<Uri>

    @Before
    fun recordExistingCopies() {
        existingCopies = screenshotCopies()
    }

    @After
    fun cleanUp() {
        for (uri in ownedFixtures + (screenshotCopies() - existingCopies)) {
            resolver.delete(uri, null, null)
        }
    }

    @Test
    fun replaceWritableScreenshotInSameRow() {
        val original = insertImage(bitmap(Color.BLUE, 80))
        val edited = bitmap(Color.GREEN, 16)

        assertEquals(SaveResult.REPLACED, saveEditedPng(context, edited, original))
        assertArrayEquals(png(edited), read(original))
        assertEquals(existingCopies, screenshotCopies())
    }

    @Test
    fun deniedWriteCreatesCopyAndKeepsOriginalBytes() {
        val original = insertImage(bitmap(Color.BLUE, 80))
        val originalBytes = read(original)
        val readOnly = checkNotNull(MediaStore.getRedactedUri(resolver, original))
        val edited = bitmap(Color.GREEN, 16)

        assertEquals(SaveResult.COPY, saveEditedPng(context, edited, readOnly))
        assertArrayEquals(png(edited), read((screenshotCopies() - existingCopies).single()))
        assertArrayEquals(originalBytes, read(original))
    }

    @Test
    fun importedImageCreatesNewPngInScreenshots() {
        val edited = bitmap(Color.RED, 16)
        assertEquals(SaveResult.COPY, saveEditedPng(context, edited, null))
        val copy = (screenshotCopies() - existingCopies).single()
        assertArrayEquals(png(edited), read(copy))
        assertEquals("Pictures/Screenshots/", queryString(copy, MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals("image/png", resolver.getType(copy))
    }

    @Test
    fun reopeningAnInterruptedSaveRestoresOriginalBytes() {
        val original = insertImage(bitmap(Color.BLUE, 80))
        val originalBytes = read(original)
        val backup = pendingBackup(context, original)
        try {
            backup.parentFile?.mkdirs()
            backup.writeBytes(originalBytes)
            checkNotNull(resolver.openOutputStream(original, "wt")).use { it.write(byteArrayOf(1, 2)) }

            restoreInterruptedSave(context, original)

            assertArrayEquals(originalBytes, read(original))
            assertFalse(backup.exists())
        } finally {
            backup.delete()
        }
    }

    @Test
    fun launcherCanRecoverBackupWhenOriginalCannotBeReopened() {
        val original = insertImage(bitmap(Color.BLUE, 80))
        val originalBytes = read(original)
        val backup = pendingBackup(context, original)
        try {
            backup.parentFile?.mkdirs()
            backup.writeBytes(originalBytes)

            assertTrue(exportInterruptedBackups(context))
            assertArrayEquals(originalBytes, read((screenshotCopies() - existingCopies).single()))
            assertFalse(backup.exists())
        } finally {
            backup.delete()
        }
    }

    @Test
    fun shareUriContainsThePng() {
        val edited = bitmap(Color.MAGENTA, 16)
        val shared = createShareUri(context, edited)
        assertNotNull(shared)
        assertEquals("content", shared.scheme)
        assertEquals("${context.packageName}.fileprovider", shared.authority)
        assertArrayEquals(png(edited), read(shared))
    }

    private fun insertImage(bitmap: Bitmap): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "EditorTest_${UUID.randomUUID()}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Screenshots")
        }
        val uri = checkNotNull(resolver.insert(images, values))
        ownedFixtures += uri
        checkNotNull(resolver.openOutputStream(uri)).use { it.write(png(bitmap)) }
        return uri
    }

    private fun screenshotCopies(): Set<Uri> =
        checkNotNull(resolver.query(
            images,
            arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?",
            arrayOf("ScreenshotEdit%"),
            null,
        )).use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    add(ContentUris.withAppendedId(images, cursor.getLong(0)))
                }
            }
        }

    private fun queryString(uri: Uri, column: String): String =
        checkNotNull(resolver.query(uri, arrayOf(column), null, null, null)).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getString(0)
        }

    private fun read(uri: Uri): ByteArray = checkNotNull(resolver.openInputStream(uri)).use { it.readBytes() }

    private fun bitmap(color: Int, size: Int): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun png(bitmap: Bitmap): ByteArray =
        ByteArrayOutputStream().use { output ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }
}
