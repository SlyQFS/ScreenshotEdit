/*
 * Copyright (C) 2026 The AviumUI Project
 * Modified for standalone use on LineageOS 24.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.avium.screenshotedit.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.avium.screenshotedit.R
import org.avium.screenshotedit.model.EditorHistory
import org.avium.screenshotedit.model.EditorTool
import org.avium.screenshotedit.model.LoadedImage
import org.avium.screenshotedit.model.initialHistory
import org.avium.screenshotedit.ui.components.EditorBottomBar
import org.avium.screenshotedit.ui.components.EditorCanvas
import org.avium.screenshotedit.ui.components.EditorColors
import org.avium.screenshotedit.ui.components.EditorTopBar
import org.avium.screenshotedit.ui.components.ErrorBanner
import org.avium.screenshotedit.ui.components.ImportState
import org.avium.screenshotedit.ui.components.LoadingState
import org.avium.screenshotedit.util.RestoreFailedException
import org.avium.screenshotedit.util.SaveResult
import org.avium.screenshotedit.util.createShareUri
import org.avium.screenshotedit.util.decodeBitmap
import org.avium.screenshotedit.util.deleteImageUri
import org.avium.screenshotedit.util.exportInterruptedBackups
import org.avium.screenshotedit.util.renderEditedBitmap
import org.avium.screenshotedit.util.restoreInterruptedSave
import org.avium.screenshotedit.util.saveEditedPng

@Composable
fun ScreenshotEditorScreen(
    initialUri: Uri?,
    isScreenshot: Boolean,
    onClose: () -> Unit,
    onShare: (Uri) -> Unit,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf<LoadedImage?>(null) }
    var history by remember { mutableStateOf<EditorHistory?>(null) }
    var tool by rememberSaveable { mutableStateOf(EditorTool.Crop) }
    var selectedColor by remember { mutableStateOf(Color(0xFF00A7F7)) }
    var strokeWidth by rememberSaveable { mutableStateOf(16f) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val loadError = stringResource(R.string.error_load_image)
    val saveError = stringResource(R.string.error_save_image)
    val shareError = stringResource(R.string.error_share_image)
    val deleteError = stringResource(R.string.error_delete_image)
    val savedMessage = stringResource(R.string.saved)
    val savedCopyMessage = stringResource(R.string.saved_copy)
    val restoreError = stringResource(R.string.error_restore_image)
    val recoveredMessage = stringResource(R.string.recovered_copy)

    BackHandler(enabled = saving) {}

    fun loadUri(uri: Uri, canWrite: Boolean) {
        loading = true
        error = null
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    if (canWrite) restoreInterruptedSave(context, uri)
                    decodeBitmap(context, uri)
                }
                loaded = LoadedImage(bitmap, uri, canWrite)
                history = bitmap.initialHistory()
                tool = EditorTool.Crop
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RestoreFailedException) {
                error = restoreError
            } catch (_: Exception) {
                error = loadError
            } finally {
                loading = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) loadUri(uri, canWrite = false)
    }

    val deleteRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        saving = false
        if (result.resultCode == Activity.RESULT_OK) {
            loaded = null
            history = null
            error = null
            onClose()
        }
    }

    LaunchedEffect(initialUri) {
        if (initialUri != null && loaded == null) {
            loadUri(initialUri, canWrite = isScreenshot)
        } else if (initialUri == null) {
            try {
                if (withContext(Dispatchers.IO) { exportInterruptedBackups(context) }) {
                    Toast.makeText(context, recoveredMessage, Toast.LENGTH_LONG).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = restoreError
            }
        }
    }

    fun saveResult() {
        if (saving) return
        val image = loaded ?: return
        val document = history?.current ?: return
        saving = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val output = renderEditedBitmap(image.bitmap, document)
                    try {
                        saveEditedPng(context, output, image.sourceUri.takeIf { image.canWriteSource })
                    } finally {
                        output.recycle()
                    }
                }
                val message = if (result == SaveResult.COPY) savedCopyMessage else savedMessage
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                onDone()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: RestoreFailedException) {
                error = restoreError
            } catch (_: Exception) {
                error = saveError
            } finally {
                saving = false
            }
        }
    }

    fun shareResult() {
        if (saving) return
        val image = loaded ?: return
        val document = history?.current ?: return
        saving = true
        error = null
        scope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    val output = renderEditedBitmap(image.bitmap, document)
                    try {
                        createShareUri(context, output)
                    } finally {
                        output.recycle()
                    }
                }
                onShare(uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = shareError
            } finally {
                saving = false
            }
        }
    }

    fun deleteCurrentImage() {
        if (saving) return
        val image = loaded?.takeIf { it.canWriteSource } ?: return
        val uri = image.sourceUri ?: return
        saving = true
        scope.launch {
            val deleted = runCatching {
                withContext(Dispatchers.IO) { deleteImageUri(context, uri) }
            }.getOrDefault(false)
            if (deleted) {
                saving = false
                loaded = null
                history = null
                error = null
                onClose()
                return@launch
            }

            val request = runCatching {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
            }.getOrElse {
                saving = false
                error = deleteError
                return@launch
            }
            runCatching {
                deleteRequest.launch(request)
            }.onFailure {
                saving = false
                error = deleteError
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            EditorTopBar(
                hasImage = loaded != null,
                canDelete = loaded?.canWriteSource == true,
                canUndo = history?.undo?.isNotEmpty() == true,
                canRedo = history?.redo?.isNotEmpty() == true,
                saving = saving,
                onClose = onClose,
                onDelete = { deleteCurrentImage() },
                onUndo = { history = history?.undo() },
                onRedo = { history = history?.redo() },
                onShare = { shareResult() },
                onDone = ::saveResult
            )
        },
        bottomBar = {
            if (loaded != null) {
                EditorBottomBar(
                    tool = tool,
                    color = selectedColor,
                    strokeWidth = strokeWidth,
                    onToolChange = { tool = it },
                    onColorChange = { selectedColor = it },
                    onWidthChange = { strokeWidth = it }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                when {
                    loaded != null && history != null -> {
                        EditorCanvas(
                            modifier = Modifier.fillMaxSize(),
                            image = loaded!!.bitmap,
                            document = history!!.current,
                            tool = tool,
                            color = selectedColor,
                            strokeWidth = strokeWidth,
                            onCommit = { history = history?.push(it) },
                        )
                    }
                    loading -> LoadingState()
                    else -> ImportState(
                        error = error,
                        onPick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )
                }

                error?.let { message ->
                    ErrorBanner(
                        message = message,
                        onDismiss = { error = null },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(16.dp)
                    )
                }
            }
        }
    }
}
