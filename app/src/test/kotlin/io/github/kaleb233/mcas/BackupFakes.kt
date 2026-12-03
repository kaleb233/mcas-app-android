package io.github.kaleb233.mcas

import io.github.kaleb233.mcas.data.backup.BackupFolder
import io.github.kaleb233.mcas.data.backup.BackupScheduler
import io.github.kaleb233.mcas.data.backup.BackupState
import io.github.kaleb233.mcas.data.backup.BackupStore
import io.github.kaleb233.mcas.data.backup.Documents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class MemoryBackupStore(initial: BackupState = BackupState()) : BackupStore {
    val current = MutableStateFlow(initial)
    override val state: StateFlow<BackupState> = current

    override suspend fun update(change: (BackupState) -> BackupState) {
        current.value = change(current.value)
    }
}

class FakeScheduler : BackupScheduler {
    var scheduled = false
    var runs = 0

    override fun schedule() {
        scheduled = true
    }

    override fun runNow() {
        runs++
    }

    override fun cancel() {
        scheduled = false
    }
}

/**
 * Documents as plain files: a document is a file's path, a folder a directory's. Like the providers on phones, a
 * folder can become unreachable (permission lost), full, unable to rename, or change what arrives.
 */
class FileDocuments : Documents {
    val kept = mutableSetOf<String>()
    var unreachable = false
    var full = false
    var canRename = true

    /** The first byte written arrives changed (a provider that damages files). */
    var damaging = false

    private fun reachable() {
        if (unreachable) throw SecurityException("no permission for the folder")
    }

    override fun output(document: String): OutputStream {
        reachable()
        val file = File(document)
        if (file.parentFile?.isDirectory != true) throw FileNotFoundException(document)
        return object : FilterOutputStream(FileOutputStream(file)) {
            private var first = true

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (full) throw IOException("write failed: ENOSPC (No space left on device)")
                if (len == 0) return
                val bytes = b.copyOfRange(off, off + len)
                if (damaging && first) bytes[0] = (bytes[0].toInt() xor 1).toByte()
                first = false
                out.write(bytes)
            }

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        }
    }

    override fun input(document: String): InputStream {
        reachable()
        return FileInputStream(document)
    }

    override fun delete(document: String): Boolean = !unreachable && File(document).delete()

    override fun keep(folder: String) {
        reachable()
        kept += folder
    }

    override fun release(folder: String) {
        kept -= folder
    }

    override fun folder(folder: String): BackupFolder = object : BackupFolder {
        private val dir = File(folder)

        private fun existing(): File {
            reachable()
            if (!dir.isDirectory) throw FileNotFoundException(folder)
            return dir
        }

        override fun displayName(): String = existing().name

        override fun files(): Map<String, String> = existing().listFiles()!!.associate { it.name to it.path }

        override fun create(name: String): String {
            val file = File(existing(), name)
            if (!file.createNewFile()) throw IOException("$name exists")
            return file.path
        }

        override fun rename(document: String, name: String): String? {
            if (!canRename) return null
            val target = File(existing(), name)
            return if (!target.exists() && File(document).renameTo(target)) target.path else null
        }
    }
}
