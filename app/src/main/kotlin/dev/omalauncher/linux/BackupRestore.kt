package dev.omalauncher.linux

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.zip.GZIPOutputStream
import java.util.zip.GZIPInputStream

object BackupRestore {
    const val MAX_ARCHIVE_BYTES = 2_147_483_648L
    const val MAX_EXPANDED = 1_073_741_824L
    private const val BUFFER_SIZE = 64 * 1024
    enum class Kind { FILE, DIRECTORY, LINK }
    data class Record(val path: String, val kind: Kind, val size: Long = 0, val link: String = "")

    fun copyCapped(input: java.io.InputStream, destination: File) {
        destination.parentFile?.mkdirs()
        var total = 0L
        val temp = File(destination.parentFile, "${destination.name}.part")
        try {
            input.use { source ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_ARCHIVE_BYTES) throw IOException("Backup archive is too large")
                        out.write(buffer, 0, count)
                    }
                }
            }
            if (total == 0L) throw IOException("Backup archive is empty")
            if (!temp.renameTo(destination)) throw IOException("Cannot stage backup archive")
        } catch (e: Throwable) {
            temp.delete()
            throw e
        }
    }

    fun restore(archive: File, proot: Proot) {
        val stage = File(proot.filesDir, "backup-restore-${UUID.randomUUID()}")
        if (!stage.mkdirs()) throw IOException("Cannot create backup staging directory")
        try {
            val records = stageArchive(archive, stage)
            apply(records, stage, { relative -> proot.hostFile("/root/$relative") }, proot.backupRoots)
        } finally {
            stage.deleteRecursively()
        }
    }

    fun create(proot: Proot, destination: File) {
        create(destination, { guest -> proot.hostFile("/root/$guest") }, proot.backupGuestBinds)
    }

    fun create(destination: File, hostFile: (String) -> File, bindPaths: List<String> = emptyList()) {
        destination.parentFile?.mkdirs()
        val temp = File(destination.parentFile, "${destination.name}.part")
        try {
            var expanded = 0L
            GZIPOutputStream(LimitOutputStream(temp.outputStream().buffered(), MAX_ARCHIVE_BYTES)).use { gzip ->
                TarArchiveOutputStream(gzip).use { tar ->
                    tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    val emittedEntries = mutableSetOf<String>()
                    for (root in EXPORT_ROOTS) {
                        val rootFile = hostFile(root)
                        if (!rootFile.exists() && !Files.isSymbolicLink(rootFile.toPath())) continue
                        expanded = walk(root, hostFile, tar, emittedEntries, expanded)
                    }
                    for (bind in bindPaths) {
                        val file = hostFile(bind)
                        if (file.exists() || Files.isSymbolicLink(file.toPath())) {
                            expanded = walk(bind, hostFile, tar, emittedEntries, expanded)
                        }
                    }
                    tar.finish()
                }
            }
            if (temp.length() > MAX_ARCHIVE_BYTES) throw IOException("Backup archive is too large")
            if (!temp.renameTo(destination)) throw IOException("Cannot create backup archive")
        } catch (e: Throwable) {
            temp.delete()
            throw e
        }
    }

    private fun walk(relative: String, hostFile: (String) -> File, tar: TarArchiveOutputStream, emittedEntries: MutableSet<String>, expanded: Long): Long {
        val file = hostFile(relative)
        val path = file.toPath()
        if (Files.isSymbolicLink(path)) {
            val parts = validatePath(relative)
            approvedPath(parts, false)
            val link = Files.readSymbolicLink(path).toString()
            if (safeLink(relative, link) && emittedEntries.add(relative)) {
                val entry = TarArchiveEntry(relative, TarArchiveEntry.LF_SYMLINK).apply { linkName = link }
                tar.putArchiveEntry(entry)
                tar.closeArchiveEntry()
            }
            return expanded
        } else if (file.isDirectory) {
            val parts = validatePath(relative, true)
            approvedPath(parts, true)
            if (emittedEntries.add("$relative/")) {
                tar.putArchiveEntry(TarArchiveEntry("$relative/").apply { isDirectory = true })
                tar.closeArchiveEntry()
            }
            var total = expanded
            file.listFiles()?.sortedBy { it.name }?.forEach { child ->
                total = walk("$relative/${child.name}", hostFile, tar, emittedEntries, total)
            }
            return total
        } else if (file.isFile) {
            val parts = validatePath(relative)
            approvedPath(parts, false)
            val size = file.length()
            if (!emittedEntries.add(relative)) return expanded
            val total = checkedExpanded(expanded, size)
            tar.putArchiveEntry(TarArchiveEntry(relative).apply { size = file.length() })
            file.inputStream().buffered().use { input -> input.copyTo(tar, BUFFER_SIZE) }
            tar.closeArchiveEntry()
            return total
        }
        return expanded
    }

    private val EXPORT_ROOTS = listOf(".config", ".local/share/opencode", ".local/state/opencode", ".cache/opencode")

    private class LimitOutputStream(output: java.io.OutputStream, private val limit: Long) : java.io.FilterOutputStream(output) {
        private var written = 0L
        override fun write(b: Int) {
            if (++written > limit) throw IOException("Backup archive is too large")
            out.write(b)
        }
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            written += length
            if (written > limit) throw IOException("Backup archive is too large")
            out.write(bytes, offset, length)
        }
    }

    fun read(archive: File): List<Record> {
        val stage = File(archive.parentFile, "backup-validate-${UUID.randomUUID()}")
        if (!stage.mkdirs()) throw IOException("Cannot create backup staging directory")
        try {
            return stageArchive(archive, stage)
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun stageArchive(archive: File, stage: File): List<Record> {
        if (!archive.isFile || archive.length() > MAX_ARCHIVE_BYTES) throw IOException("Backup archive is too large or missing")
        var expanded = 0L
        val records = mutableListOf<Record>()
        GZIPInputStream(FileInputStream(archive).buffered()).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
                while (true) {
                    val entry = tar.nextTarEntry ?: break
                    val raw = validatePath(entry.name, entry.isDirectory)
                    val relative = approvedPath(raw, entry.isDirectory)
                    val kind = when {
                        entry.isDirectory -> Kind.DIRECTORY
                        entry.isFile -> Kind.FILE
                        entry.isSymbolicLink -> Kind.LINK
                        else -> throw IOException("Unsupported backup entry: ${entry.name}")
                    }
                    if (kind == Kind.FILE) {
                        expanded = checkedExpanded(expanded, entry.size)
                    }
                    val record = Record(relative, kind, entry.size, entry.linkName)
                    records += record
                    if (kind == Kind.FILE) {
                        val output = stagePath(stage, relative)
                        output.parentFile?.mkdirs()
                        var remaining = entry.size
                        output.outputStream().use { out ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (remaining > 0) {
                                val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                if (count < 0) throw IOException("Truncated backup member: ${entry.name}")
                                out.write(buffer, 0, count)
                                remaining -= count
                            }
                        }
                    } else if (kind == Kind.LINK && safeLink(relative, entry.linkName)) {
                        records[records.lastIndex] = record.copy(link = entry.linkName)
                    } else if (kind == Kind.LINK) {
                        records[records.lastIndex] = record.copy(link = "")
                    }
                }
            }
        }
        return records
    }

    fun apply(records: List<Record>, stage: File, hostFile: (String) -> File, allowedRoots: List<File>) {
        for (record in records.filter { it.kind != Kind.LINK }) {
            val dest = hostFile(record.path)
            ensureSafeParents(dest, allowedRoots)
            if (record.kind == Kind.DIRECTORY) {
                if (!dest.exists()) Files.createDirectories(dest.toPath())
            } else {
                Files.createDirectories(dest.parentFile.toPath())
                if (Files.isSymbolicLink(dest.toPath())) throw IOException("Backup target is a symlink: ${record.path}")
                Files.copy(stagePath(stage, record.path).toPath(), dest.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
        for (record in records.filter { it.kind == Kind.LINK && it.link.isNotEmpty() }) {
            val dest = hostFile(record.path)
            ensureSafeParents(dest, allowedRoots)
            Files.createDirectories(dest.parentFile.toPath())
            if (Files.exists(dest.toPath(), LinkOption.NOFOLLOW_LINKS)) Files.delete(dest.toPath())
            Files.createSymbolicLink(dest.toPath(), Path.of(record.link))
        }
    }

    fun validatePath(name: String, directory: Boolean = false): List<String> {
        if (name.startsWith("/") || name.contains('\\')) throw IOException("Unsafe backup path: $name")
        val trimmed = if (directory) name.removeSuffix("/") else name
        val parts = trimmed.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) throw IOException("Unsafe backup path: $name")
        return parts
    }

    fun approvedPath(parts: List<String>, directory: Boolean): String {
        val p = parts.joinToString("/")
        val allowedFile =
            parts.size >= 2 && parts[0] == ".config" ||
                parts.size >= 3 && parts[0] == ".local" && parts[1] in setOf("share", "state") && parts[2] == "opencode" ||
                parts.size >= 2 && parts[0] == ".cache" && parts[1] == "opencode"
        val allowedDirectory =
                p in setOf(".config", ".local", ".local/share", ".local/state", ".cache") ||
                p == ".local/share/opencode" || p == ".local/state/opencode" || p == ".cache/opencode" ||
                p.startsWith(".config/") || p.startsWith(".local/share/opencode/") ||
                p.startsWith(".local/state/opencode/") || p.startsWith(".cache/opencode/")
        if (!(if (directory) allowedDirectory else allowedFile)) throw IOException("Unsupported backup path: $p")
        return p
    }

    fun safeLink(path: String, link: String): Boolean {
        if (link.isEmpty() || link.startsWith("/") || link.contains('\\')) return false
        val target = Path.of(path).parent.resolve(link).normalize()
        if (target.isAbsolute || target.any { it.toString() == ".." }) return false
        return try {
            approvedPath(target.map { it.toString() }, true)
            true
        } catch (_: IOException) {
            false
        }
    }

    fun checkedExpanded(current: Long, addition: Long): Long {
        val total = Math.addExact(current, addition)
        if (total > MAX_EXPANDED) throw IOException("Backup expands beyond size limit")
        return total
    }

    private fun stagePath(stage: File, relative: String) = File(stage, relative)

    private fun ensureSafeParents(target: File, allowedRoots: List<File>) {
        val path = target.toPath().toAbsolutePath().normalize()
        val root = allowedRoots.map { it.canonicalFile.toPath() }.firstOrNull { path.startsWith(it) }
            ?: throw IOException("Invalid backup destination")
        var current: Path? = path
        while (current != null && current.startsWith(root)) {
            if (Files.isSymbolicLink(current)) throw IOException("Backup destination contains a symlink")
            if (current == root) break
            current = current.parent
        }
    }
}
