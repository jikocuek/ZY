package com.zy.archiver

import com.github.junrar.Junrar
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.File
import java.io.InputStream

object Archive {
    private val types = listOf(".zip", ".apk", ".jar", ".7z", ".rar", ".tar", ".tar.gz", ".tgz", ".tar.bz2", ".tar.xz", ".gz", ".bz2", ".xz")
    fun isArchive(f: File) = f.isFile && types.any { f.name.lowercase().endsWith(it) }

    fun unique(f: File): File {
        if (!f.exists()) return f
        val ext = if (f.isFile && f.extension.isNotEmpty()) "." + f.extension else ""
        val base = f.name.removeSuffix(ext)
        return generateSequence(2) { it + 1 }.map { File(f.parentFile, "$base ($it)$ext") }.first { !it.exists() }
    }

    private fun safe(root: File, name: String): File {
        val out = File(root, name)
        require(out.canonicalPath.startsWith(root.canonicalPath + File.separator)) { "Arsip berisi path berbahaya" }
        return out
    }

    private fun write(out: File, input: InputStream) {
        out.parentFile?.mkdirs()
        out.outputStream().use { input.copyTo(it) }
    }

    fun extract(src: File, password: String) {
        val n = src.name.lowercase()
        val base = src.name.substringBefore('.').ifEmpty { "hasil" }
        val dir = unique(File(src.parentFile, base)).apply { mkdirs() }
        try {
            when {
                n.endsWith(".zip") || n.endsWith(".apk") || n.endsWith(".jar") -> ZipFile(src).use { z ->
                    if (z.isEncrypted) z.setPassword(password.toCharArray())
                    z.fileHeaders.forEach { safe(dir, it.fileName) }
                    z.extractAll(dir.path)
                }
                n.endsWith(".7z") -> SevenZFile(src, password.toCharArray()).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val out = safe(dir, e.name)
                        if (e.isDirectory) out.mkdirs() else write(out, z.getInputStream(e))
                    }
                }
                n.endsWith(".rar") -> Junrar.extract(src, dir, password.ifEmpty { null })
                else -> {
                    val raw = src.inputStream().buffered()
                    val stream: InputStream = when {
                        n.endsWith("gz") -> GzipCompressorInputStream(raw)
                        n.endsWith("bz2") -> BZip2CompressorInputStream(raw)
                        n.endsWith("xz") -> XZCompressorInputStream(raw)
                        else -> raw
                    }
                    stream.use { s ->
                        if (".tar" in n || n.endsWith(".tgz")) {
                            val tar = TarArchiveInputStream(s)
                            while (true) {
                                val e = tar.nextEntry ?: break
                                val out = safe(dir, e.name)
                                if (e.isDirectory) out.mkdirs() else if (e.isFile) write(out, tar)
                            }
                        } else write(File(dir, src.nameWithoutExtension), s)
                    }
                }
            }
        } catch (e: Throwable) { dir.deleteRecursively(); throw e }
    }

    private fun entries(files: List<File>) = files.flatMap { root ->
        root.walkTopDown().map { it to it.relativeTo(root.parentFile!!).invariantSeparatorsPath }.toList()
    }

    fun compress(files: List<File>, name: String, format: String, password: String) {
        val out = unique(File(files[0].parentFile, "$name.$format"))
        try {
            when (format) {
                "zip" -> ZipFile(out, password.ifEmpty { null }?.toCharArray()).use { z ->
                    val p = ZipParameters()
                    if (password.isNotEmpty()) { p.isEncryptFiles = true; p.encryptionMethod = EncryptionMethod.AES }
                    files.forEach { if (it.isDirectory) z.addFolder(it, p) else z.addFile(it, p) }
                }
                "7z" -> (if (password.isEmpty()) SevenZOutputFile(out) else SevenZOutputFile(out, password.toCharArray())).use { z ->
                    entries(files).forEach { (f, path) ->
                        z.putArchiveEntry(z.createArchiveEntry(f, path))
                        if (f.isFile) f.inputStream().use { z.write(it) }
                        z.closeArchiveEntry()
                    }
                }
                else -> TarArchiveOutputStream(GzipCompressorOutputStream(out.outputStream().buffered())).use { t ->
                    t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    entries(files).forEach { (f, path) ->
                        t.putArchiveEntry(t.createArchiveEntry(f, path))
                        if (f.isFile) f.inputStream().use { it.copyTo(t) }
                        t.closeArchiveEntry()
                    }
                }
            }
        } catch (e: Throwable) { out.delete(); throw e }
    }
}
