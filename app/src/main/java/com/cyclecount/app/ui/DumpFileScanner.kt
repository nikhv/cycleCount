package com.cyclecount.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.cyclecount.app.data.DumpStateParser
import com.cyclecount.app.data.DumpStateReport

object DumpFileScanner {

    fun scanSingleFile(
        context: Context,
        uri: Uri,
        onProgress: (Int) -> Unit
    ): DumpStateReport {
        val fileName = resolveDisplayName(context, uri) ?: "dumpState"
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected file.")
        return stream.use { input ->
            DumpStateParser.parseStream(input, fileName, onProgress = onProgress)
        }
    }

    fun scanLogFolderForLatestDump(
        context: Context,
        treeUri: Uri,
        onProgress: (Int) -> Unit
    ): DumpStateReport {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("Unable to access selected folder.")

        val candidates = root.listFiles()
            .filter { file ->
                file.isFile && (file.name?.contains("dumpState", ignoreCase = true) == true)
            }
            .sortedByDescending { it.lastModified() }

        val target = candidates.firstOrNull()
            ?: throw IllegalStateException(
                "No dumpState_* file found in \"${root.name ?: "selected folder"}\". " +
                    "Make sure you ran \"Copy to sdcard (include CP Ramdump)\" in *#9900# first."
            )

        val fileName = target.name ?: "dumpState"
        val stream = context.contentResolver.openInputStream(target.uri)
            ?: throw IllegalStateException("Unable to read $fileName.")

        return stream.use { input ->
            DumpStateParser.parseStream(input, fileName, onProgress = onProgress)
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return cursor.getString(idx)
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
