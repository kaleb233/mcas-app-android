package io.github.kaleb233.mcas.data.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Files outside the app, which the person chose in the system's dialogs (Storage Access Framework), by their URI. The
 * app reaches nothing else; tests use a folder of plain files.
 */
interface Documents {
    /** Writes [document] (a new, empty one, or one to replace). */
    fun output(document: String): OutputStream

    fun input(document: String): InputStream

    /** Deletes [document]; false when that was not possible. */
    fun delete(document: String): Boolean

    /** Keeps the permission for [folder] across restarts of the app and the phone. */
    fun keep(folder: String)

    fun release(folder: String)

    fun folder(folder: String): BackupFolder
}

/** A folder the app may write to. Every call throws when the folder cannot be reached (gone, or permission lost). */
interface BackupFolder {
    /** Its name as the person sees it. */
    fun displayName(): String?

    /** The files in the folder: name → document. */
    fun files(): Map<String, String>

    /** A new, empty file named [name]; returns its document. */
    fun create(name: String): String

    /** Renames [document] to [name]: its document afterwards, or null when the folder cannot rename files. */
    fun rename(document: String, name: String): String?
}

class AndroidDocuments(context: Context) : Documents {
    private val resolver: ContentResolver = context.applicationContext.contentResolver

    override fun output(document: String): OutputStream {
        val uri = document.toUri()
        // "wt" truncates a file the person chose to replace; not every provider knows "t".
        val truncating = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: UnsupportedOperationException) {
            null
        }
        return truncating ?: resolver.openOutputStream(uri, "w") ?: throw FileNotFoundException("cannot write the document")
    }

    override fun input(document: String): InputStream =
        resolver.openInputStream(document.toUri()) ?: throw FileNotFoundException("cannot read the document")

    override fun delete(document: String): Boolean = try {
        DocumentsContract.deleteDocument(resolver, document.toUri())
    } catch (e: Exception) {
        false
    }

    override fun keep(folder: String) = resolver.takePersistableUriPermission(folder.toUri(), ACCESS)

    override fun release(folder: String) {
        try {
            resolver.releasePersistableUriPermission(folder.toUri(), ACCESS)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    override fun folder(folder: String): BackupFolder = TreeFolder(resolver, folder)

    private class TreeFolder(private val resolver: ContentResolver, folder: String) : BackupFolder {
        private val tree = folder.toUri()
        private val id: String = DocumentsContract.getTreeDocumentId(tree)
        private val self = DocumentsContract.buildDocumentUriUsingTree(tree, id)

        override fun displayName(): String? =
            resolver.query(self, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }

        override fun files(): Map<String, String> {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cursor = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?: throw FileNotFoundException("cannot list the folder")
            return cursor.use { c ->
                buildMap {
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        put(name, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString())
                    }
                }
            }
        }

        override fun create(name: String): String =
            // application/octet-stream keeps the name as it is (no extension added).
            DocumentsContract.createDocument(resolver, self, "application/octet-stream", name)?.toString()
                ?: throw IOException("cannot create a file in the folder")

        override fun rename(document: String, name: String): String? = try {
            DocumentsContract.renameDocument(resolver, document.toUri(), name)?.toString()
        } catch (e: Exception) {
            // Not every provider renames (UnsupportedOperationException); the caller writes the file under its name.
            null
        }
    }

    private companion object {
        const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
