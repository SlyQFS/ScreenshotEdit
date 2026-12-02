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

package org.avium.screenshotedit

import android.content.ClipData
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import org.avium.screenshotedit.ui.screens.ScreenshotEditorScreen
import org.avium.screenshotedit.ui.theme.ScreenshotEditTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val source = intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
        val isScreenshot = intent.action == Intent.ACTION_EDIT &&
            intent.getStringExtra(EditorContract.EDIT_SOURCE) == EditorContract.SCREENSHOT &&
            intent.type == "image/png" && source?.authority == MediaStore.AUTHORITY
        setContent {
            ScreenshotEditTheme {
                ScreenshotEditorScreen(
                    initialUri = source,
                    isScreenshot = isScreenshot,
                    onClose = { finish() },
                    onShare = { uri -> shareImage(uri) },
                    onDone = {
                        setResult(RESULT_OK)
                        finish()
                    }
                )
            }
        }
    }

    private fun shareImage(uri: Uri) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("Screenshot", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_image)))
    }
}
