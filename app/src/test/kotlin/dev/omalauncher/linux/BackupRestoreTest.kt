package dev.omalauncher.linux

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.GZIPOutputStream
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream

class BackupRestoreTest {
    @Test fun readsDirectoriesWithTrailingSlashAndAllowedParentDirectories() {
        val archive = archive(
            listOf(
                Dir(".local/"), Dir(".local/share/"), Dir(".local/share/opencode/"),
                Dir(".config/"), Dir(".cache/"), Dir(".cache/opencode/"),
                FileEntry(".local/share/opencode/auth.json", "contents"),
                Link(".cache/opencode/node_modules/.bin/tool", "../pkg/bin/tool"),
            ),
        )
        val result = BackupRestore.read(archive)
        assertTrue(result.any { it.path == ".local/share/opencode" && it.kind == BackupRestore.Kind.DIRECTORY })
        assertTrue(result.any { it.kind == BackupRestore.Kind.LINK && it.link == "../pkg/bin/tool" })
    }

    @Test fun rejectsTraversalAbsoluteUnexpectedAndSpecialMembers() {
        for (entry in listOf(FileEntry("../escape", "x"), FileEntry("/root/.config/x", "x"), FileEntry(".ssh/secret", "x"), Special(".config/fifo"))) {
            assertFailsArchive(listOf(entry))
        }
    }

    @Test fun skipsEscapingAndAbsoluteLinksButAllowsContainedRelativeLink() {
        val archive = archive(
            listOf(
                Link(".cache/opencode/node_modules/.bin/tool", "../pkg/bin/tool"),
                Link(".cache/opencode/escape", "../../../../etc/passwd"),
                Link(".config/btop/themes/current.theme", "/root/.local/state/omarchy/current/theme/btop.theme"),
            ),
        )
        val records = BackupRestore.read(archive)
        assertEquals(3, records.size)
        assertEquals("../pkg/bin/tool", records[0].link)
        assertEquals("", records[1].link)
        assertEquals("", records[2].link)
    }

    @Test fun rejectsMalformedArchiveAndExpandedSizeLimit() {
        val bad = File.createTempFile("bad-backup", ".tar.gz")
        bad.writeBytes(byteArrayOf(1, 2, 3))
        try { BackupRestore.read(bad); fail() } catch (_: Exception) {} finally { bad.delete() }
        try {
            BackupRestore.checkedExpanded(0, BackupRestore.MAX_EXPANDED + 1)
            fail()
        } catch (_: IOException) {
            assertTrue(true)
        }
    }

    @Test fun createsFixtureCompatibleGzipTarWithSafeLinks() {
        val source = Files.createTempDirectory("backup-source").toFile()
        val output = File.createTempFile("backup-created", ".tar.gz")
        try {
            val cache = File(source, ".cache/opencode/node_modules/.bin")
            cache.mkdirs()
            File(cache, "tool").apply { writeText("binary") }
            java.nio.file.Files.createSymbolicLink(File(cache, "tool-link").toPath(), java.nio.file.Path.of("tool"))
            val placeholder = File(source, ".config/omalauncher/style").apply { mkdirs() }
            val bind = File(source, "external-style-bind").apply { mkdirs() }
            File(bind, "settings.toml").writeText("bound")
            BackupRestore.create(output, { guest ->
                if (guest == ".config/omalauncher/style" || guest.startsWith(".config/omalauncher/style/")) {
                    File(bind, guest.removePrefix(".config/omalauncher/style").trimStart('/'))
                } else File(source, guest)
            }, listOf(".config/omalauncher/style"))
            GZIPInputStream(output.inputStream()).use { gzip ->
                TarArchiveInputStream(gzip).use { tar ->
                    val entries = generateSequence { tar.nextTarEntry }.toList()
                    assertTrue(entries.any { it.name == ".cache/opencode/node_modules/.bin/tool" && it.isFile })
                    assertTrue(entries.any { it.name == ".cache/opencode/node_modules/.bin/tool-link" && it.isSymbolicLink && it.linkName == "tool" })
                    assertTrue(entries.any { it.name == ".config/omalauncher/style/settings.toml" && it.isFile })
                }
            }
        } finally {
            source.deleteRecursively()
            output.delete()
        }
    }

    @Test fun appliesFilesAndContainedLinksToMappedBindDestination() {
        val temp = Files.createTempDirectory("restore-test").toFile()
        try {
            val stage = File(temp, "stage").apply { mkdirs() }
            val bind = File(temp, "style-bind").apply { mkdirs() }
            File(stage, ".config/omalauncher/style").mkdirs()
            File(stage, ".config/omalauncher/style/theme.toml").writeText("theme")
            val records = listOf(
                BackupRestore.Record(".config/omalauncher/style", BackupRestore.Kind.DIRECTORY),
                BackupRestore.Record(".config/omalauncher/style/theme.toml", BackupRestore.Kind.FILE, 5),
                BackupRestore.Record(".config/omalauncher/style/link.toml", BackupRestore.Kind.LINK, link = "theme.toml"),
            )
            BackupRestore.apply(
                records,
                stage,
                { relative -> if (relative.startsWith(".config/omalauncher/style")) File(bind, relative.removePrefix(".config/omalauncher/style").trimStart('/')) else File(temp, relative) },
                listOf(temp, bind),
            )
            assertEquals("theme", File(bind, "theme.toml").readText())
            assertTrue(java.nio.file.Files.isSymbolicLink(File(bind, "link.toml").toPath()))
            assertEquals("theme", File(bind, "link.toml").readText())
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test fun rejectsUnsafeMemberPaths() {
        for (path in listOf("../etc/passwd", "/root/.config/x", ".config/../../etc", ".config\\x")) {
            try { BackupRestore.validatePath(path); fail(path) } catch (_: IOException) {}
        }
    }

    private fun assertFailsArchive(entries: List<Entry>) {
        val file = archive(entries)
        try { BackupRestore.read(file); fail() } catch (_: IOException) {} finally { file.delete() }
    }

    private fun archive(entries: List<Entry>): File {
        val file = File.createTempFile("backup-test", ".tar.gz")
        GZIPOutputStream(file.outputStream()).use { gz ->
            TarArchiveOutputStream(gz).use { tar ->
                tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                for (e in entries) {
                    val entry = when (e) {
                        is Dir -> TarArchiveEntry(e.path, TarArchiveEntry.LF_DIR)
                        is FileEntry -> TarArchiveEntry(e.path).apply { setSize(e.size) }
                        is Link -> TarArchiveEntry(e.path, TarArchiveEntry.LF_SYMLINK).apply { linkName = e.target }
                        is Special -> TarArchiveEntry(e.path, TarArchiveEntry.LF_FIFO)
                    }
                    tar.putArchiveEntry(entry)
                    if (e is FileEntry) {
                        val remaining = e.size.coerceAtMost(1024 * 1024).toInt()
                        tar.write(ByteArray(remaining))
                    }
                    tar.closeArchiveEntry()
                }
                tar.finish()
            }
        }
        return file
    }

    private sealed interface Entry { val path: String }
    private data class Dir(override val path: String) : Entry
    private data class FileEntry(override val path: String, val text: String, val size: Long = text.toByteArray().size.toLong()) : Entry
    private data class Link(override val path: String, val target: String) : Entry
    private data class Special(override val path: String) : Entry
}
