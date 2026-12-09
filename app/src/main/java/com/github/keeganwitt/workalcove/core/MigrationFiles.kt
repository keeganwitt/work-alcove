package com.github.keeganwitt.workalcove.core

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.Locale

internal class MigrationFiles(
    context: Context,
) {
    private val resolver = context.contentResolver
    private val folder = File(context.filesDir, "migration")
    private val staging = File(folder, "staging")

    fun backups(): List<String> = backupFiles().map(File::getName)

    fun backUp(uris: List<Uri>): Result =
        copyAll(uris, ::displayName) { source, label ->
            if (!staging.isDirectory && !staging.mkdirs()) throw IOException("Could not open backup storage")
            val pending = File.createTempFile("backup-", ".part", staging)
            try {
                val checksum =
                    input(source).use { stream ->
                        FileOutputStream(pending).use { output ->
                            copyAndHash(stream, output).also { output.fd.sync() }
                        }
                    }
                if (!checksum.contentEquals(pending.inputStream().use(::hash))) {
                    throw IOException("Backup verification failed")
                }
                val name = safeFileName(label)
                val previous = backupFiles().associateBy(File::getName)
                val destination =
                    availableName(name) { candidate ->
                        val copy = previous[candidate] ?: return@availableName ExistingFile.MISSING
                        if (checksum.contentEquals(copy.inputStream().use(::hash))) {
                            ExistingFile.IDENTICAL
                        } else {
                            ExistingFile.DIFFERENT
                        }
                    }
                if (destination != null && !pending.renameTo(File(folder, destination))) {
                    throw IOException("Could not save the verified backup")
                }
            } finally {
                pending.delete()
            }
        }

    fun restore(tree: Uri): Result =
        copyAll(backupFiles(), File::getName) { source, label ->
            val treeId = DocumentsContract.getTreeDocumentId(tree)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, treeId)
            val children = readChildren(tree, treeId)
            val checksum = source.inputStream().use(::hash)
            val name =
                availableName(label) { candidate ->
                    val child = children[candidate] ?: return@availableName ExistingFile.MISSING
                    val matches =
                        child.mimeType != Document.MIME_TYPE_DIR &&
                            runCatching { checksum.contentEquals(input(child.uri).use(::hash)) }.getOrDefault(false)
                    if (matches) ExistingFile.IDENTICAL else ExistingFile.DIFFERENT
                } ?: return@copyAll

            val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
            val target =
                DocumentsContract.createDocument(resolver, parent, mimeType, name)
                    ?: throw IOException("Could not create a file in the destination")
            var verified = false
            try {
                val output = resolver.openOutputStream(target, "w") ?: throw IOException("Cannot write the destination")
                output.use { destination -> source.inputStream().use { it.copyTo(destination) } }
                verified = checksum.contentEquals(input(target).use(::hash))
                if (!verified) throw IOException("Restore verification failed")
            } finally {
                if (!verified) runCatching { DocumentsContract.deleteDocument(resolver, target) }
            }
        }

    private fun readChildren(
        tree: Uri,
        treeId: String,
    ): Map<String, Child> {
        val list = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val cursor =
            resolver.query(list, columns, null, null, null)
                ?: throw IOException("Could not read the destination folder")
        return cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(tree, it.getString(0))
                    put(it.getString(1), Child(uri, it.getString(2)))
                }
            }
        }
    }

    private fun backupFiles(): List<File> =
        folder
            .listFiles()
            ?.filter(File::isFile)
            ?.sortedBy(File::getName)
            .orEmpty()

    private fun input(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException("Cannot read selected file")

    private fun displayName(uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "document"

    private fun safeFileName(name: String): String =
        name
            .replace(unsafeFileNameCharacters, "_")
            .trim()
            .trim('.')
            .take(55)
            .ifBlank { "document" }

    private fun availableName(
        requested: String,
        stateOf: (String) -> ExistingFile,
    ): String? {
        val stem = requested.substringBeforeLast('.', requested)
        val extension = requested.removePrefix(stem)
        for (index in 0..999) {
            val name = if (index == 0) requested else "$stem ($index)$extension"
            when (stateOf(name)) {
                ExistingFile.MISSING -> return name
                ExistingFile.IDENTICAL -> return null
                ExistingFile.DIFFERENT -> continue
            }
        }
        throw IOException("Too many copies of the same file")
    }

    private fun hash(stream: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = stream.read(buffer)
        while (size != -1) {
            digest.update(buffer, 0, size)
            size = stream.read(buffer)
        }
        return digest.digest()
    }

    private fun copyAndHash(
        stream: InputStream,
        output: OutputStream,
    ): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(stream, digest).copyTo(output)
        return digest.digest()
    }

    private fun <T> copyAll(
        items: List<T>,
        labelOf: (T) -> String,
        copy: (T, String) -> Unit,
    ): Result {
        var verified = 0
        val failed = mutableListOf<String>()
        for (item in items) {
            var label = "document"
            try {
                label = labelOf(item)
                copy(item, label)
                verified++
            } catch (_: IOException) {
                failed.add(label)
            } catch (_: RuntimeException) {
                failed.add(label)
            }
        }
        return Result(verified, failed)
    }

    data class Result(
        val verified: Int,
        val failed: List<String>,
    )

    private data class Child(
        val uri: Uri,
        val mimeType: String?,
    )

    private enum class ExistingFile { MISSING, IDENTICAL, DIFFERENT }

    private companion object {
        val unsafeFileNameCharacters = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    }
}
