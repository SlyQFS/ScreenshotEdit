package org.avium.screenshotedit.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileDescriptor
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

internal enum class SaveResult { REPLACED, COPY }

internal class RestoreFailedException(cause: Throwable) : IOException(cause)

@Synchronized
internal fun saveEditedPng(context: Context, bitmap: Bitmap, original: Uri?): SaveResult {
    val encoded = File.createTempFile("edit-", ".png", context.cacheDir)
    try {
        encodePng(bitmap, encoded)
        if (original != null && replaceOriginal(context, original, encoded)) {
            return SaveResult.REPLACED
        }
        publishPng(context, encoded, "ScreenshotEdit")
        return SaveResult.COPY
    } finally {
        encoded.delete()
    }
}

internal fun createShareUri(context: Context, bitmap: Bitmap): Uri {
    val directory = File(context.cacheDir, "shared")
    if (!directory.isDirectory && !directory.mkdirs()) {
        throw IOException("Cannot create the share directory")
    }
    val expiry = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
    directory.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
    val file = File.createTempFile("ScreenshotEdit-", ".png", directory)
    try {
        encodePng(bitmap, file)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (failure: Exception) {
        file.delete()
        throw failure
    }
}

internal fun deleteImageUri(context: Context, uri: Uri): Boolean =
    context.contentResolver.delete(uri, null, null) > 0

internal fun pendingBackup(context: Context, uri: Uri): File {
    val id = UUID.nameUUIDFromBytes(uri.toString().toByteArray(Charsets.UTF_8))
    return File(recoveryDirectory(context), "original-$id.png")
}

private fun recoveryDirectory(context: Context): File = File(context.filesDir, "screenshot-recovery")

@Synchronized
internal fun exportInterruptedBackups(context: Context): Boolean {
    val directory = recoveryDirectory(context)
    directory.listFiles { _, name -> name.startsWith("snapshot-") }?.forEach { it.delete() }
    val backups = directory.listFiles { _, name ->
        name.startsWith("original-") && name.endsWith(".png")
    }.orEmpty()
    for (backup in backups) {
        publishPng(context, backup, "ScreenshotEdit_recovery")
        clearBackup(backup)
    }
    return backups.isNotEmpty()
}

@Synchronized
internal fun restoreInterruptedSave(context: Context, uri: Uri) {
    val backup = pendingBackup(context, uri)
    if (!backup.exists()) return
    try {
        val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
            ?: throw IOException("Cannot reopen the original screenshot")
        descriptor.use {
            val fd = it.fileDescriptor
            if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) {
                throw IOException("Cannot restore to a non-regular file")
            }
            writeFile(fd, backup)
        }
    } catch (restoreFailure: Exception) {
        preserveOriginalBackup(context, backup, restoreFailure)
    }
    clearBackup(backup)
}

private fun encodePng(bitmap: Bitmap, destination: File) {
    destination.outputStream().use { output ->
        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
            throw IOException("Cannot encode PNG")
        }
    }
}

private fun replaceOriginal(context: Context, uri: Uri, encoded: File): Boolean {
    restoreInterruptedSave(context, uri)
    val descriptor = try {
        // Opening without truncation lets us take a backup before changing the original bytes.
        context.contentResolver.openFileDescriptor(uri, "rw")
    } catch (_: SecurityException) {
        return false
    } catch (_: FileNotFoundException) {
        return false
    } catch (_: UnsupportedOperationException) {
        return false
    } ?: return false

    return descriptor.use {
        val fd = it.fileDescriptor
        if (!OsConstants.S_ISREG(Os.fstat(fd).st_mode)) return false
        val backup = pendingBackup(context, uri)
        backUpFile(fd, backup)
        try {
            writeFile(fd, encoded)
        } catch (writeFailure: Exception) {
            if (writeFailure !is IOException && writeFailure !is ErrnoException) throw writeFailure
            try {
                writeFile(fd, backup)
            } catch (restoreFailure: Exception) {
                writeFailure.addSuppressed(restoreFailure)
                preserveOriginalBackup(context, backup, writeFailure)
            }
            clearBackup(backup)
            return false
        }
        clearBackup(backup)
        true
    }
}

private fun clearBackup(backup: File) {
    if (!backup.delete() && backup.exists()) {
        throw IOException("Cannot clear the screenshot recovery file")
    }
}

private fun preserveOriginalBackup(context: Context, backup: File, failure: Exception): Nothing {
    try {
        publishPng(context, backup, "ScreenshotEdit_recovery")
        clearBackup(backup)
    } catch (publishFailure: Exception) {
        failure.addSuppressed(publishFailure)
    }
    throw RestoreFailedException(failure)
}

private fun backUpFile(fd: FileDescriptor, backup: File) {
    val directory = checkNotNull(backup.parentFile)
    if (!directory.isDirectory && !directory.mkdirs()) {
        throw IOException("Cannot create the screenshot recovery directory")
    }
    val staged = File.createTempFile("snapshot-", ".png", directory)
    try {
        val bytes = ByteArray(DEFAULT_BUFFER_SIZE)
        Os.lseek(fd, 0, OsConstants.SEEK_SET)
        staged.outputStream().use { output ->
            while (true) {
                val count = Os.read(fd, bytes, 0, bytes.size)
                if (count == 0) break
                output.write(bytes, 0, count)
            }
            output.fd.sync()
        }
        Files.move(staged.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
    } finally {
        staged.delete()
    }
}

private fun writeFile(fd: FileDescriptor, source: File) {
    val bytes = ByteArray(DEFAULT_BUFFER_SIZE)
    Os.lseek(fd, 0, OsConstants.SEEK_SET)
    source.inputStream().use { input ->
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            var offset = 0
            while (offset < count) {
                val written = Os.write(fd, bytes, offset, count - offset)
                if (written == 0) throw IOException("Unable to write the screenshot")
                offset += written
            }
        }
    }
    Os.ftruncate(fd, source.length())
    Os.fsync(fd)
}

private fun publishPng(context: Context, encoded: File, prefix: String) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "${prefix}_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Screenshots")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw IOException("Cannot create the screenshot copy")
    try {
        val output = resolver.openOutputStream(uri, "w")
            ?: throw IOException("Cannot open the screenshot copy")
        output.use { stream -> encoded.inputStream().use { it.copyTo(stream) } }
        val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        if (resolver.update(uri, published, null, null) != 1) {
            throw IOException("Cannot publish the screenshot copy")
        }
    } catch (failure: Exception) {
        try {
            resolver.delete(uri, null, null)
        } catch (cleanupFailure: Exception) {
            failure.addSuppressed(cleanupFailure)
        }
        throw failure
    }
}
