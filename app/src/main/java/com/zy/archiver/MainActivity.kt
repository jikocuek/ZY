@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.zy.archiver

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    override fun onResume() { super.onResume(); tick++ }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent {
            val dark = isSystemInDarkTheme()
            val teal = if (dark) Color(0xFF5CC4B8) else Color(0xFF1F6F68)
            MaterialTheme(if (dark) darkColorScheme(primary = teal, background = Color.Black, surface = Color(0xFF1C1C1E))
                else lightColorScheme(primary = teal, background = Color(0xFFF2F2F7), surface = Color.White)) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(tick) }
            }
        }
    }

    private fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == 0
    private fun ask() {
        if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
    }

    @Composable
    fun App(tick: Int) {
        val home = Environment.getExternalStorageDirectory()
        var dir by remember { mutableStateOf(home) }
        var version by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var sort by remember { mutableIntStateOf(0) }
        var picked by remember { mutableStateOf(setOf<File>()) }
        var clip by remember { mutableStateOf(listOf<File>()) }
        var moving by remember { mutableStateOf(false) }
        var dialog by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val ok = remember(tick) { allowed() }
        val files = remember(dir, version, query, sort, ok) {
            val order: Comparator<File> = when (sort) { 1 -> compareByDescending { it.lastModified() }; 2 -> compareByDescending { it.length() }; else -> compareBy { it.name.lowercase() } }
            dir.listFiles().orEmpty().filter { it.name.contains(query, true) }.sortedWith(compareBy<File> { !it.isDirectory }.then(order))
        }
        fun go(f: File) { dir = f; picked = emptySet(); query = "" }
        fun run(done: String, block: () -> Unit) {
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching(block) }
                busy = false; picked = emptySet(); version++
                Toast.makeText(this@MainActivity, r.exceptionOrNull()?.let { "Gagal: ${it.message}" } ?: done, Toast.LENGTH_LONG).show()
            }
        }
        BackHandler(picked.isNotEmpty() || dir != home) { if (picked.isNotEmpty()) picked = emptySet() else go(dir.parentFile ?: home) }

        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dir != home) TextButton({ go(dir.parentFile ?: home) }) { Icon(Icons.Rounded.ArrowBackIosNew, "Kembali", Modifier.size(18.dp)); Text(" Kembali") }
                Spacer(Modifier.weight(1f))
                TextButton({ sort = (sort + 1) % 3 }) { Text(listOf("Nama", "Terbaru", "Ukuran")[sort]) }
                IconButton({ dialog = "folder" }) { Icon(Icons.Rounded.CreateNewFolder, "Folder baru", tint = MaterialTheme.colorScheme.primary) }
            }
            Text(if (dir == home) "Berkas" else dir.name, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(12.dp)), singleLine = true,
                placeholder = { Text("Cari di folder ini") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (!ok) Button({ ask() }) { Text("Izinkan akses berkas") }
            else if (files.isEmpty()) Text("Tidak ada berkas di sini", Modifier.padding(16.dp))
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(files, key = { _, f -> f.path }) { i, f ->
                    val top = if (i == 0) 14.dp else 0.dp
                    val bottom = if (i == files.lastIndex) 14.dp else 0.dp
                    Column(Modifier.clip(RoundedCornerShape(top, top, bottom, bottom)).background(MaterialTheme.colorScheme.surface)
                        .combinedClickable(enabled = !busy, onLongClick = { picked = picked + f }) {
                            if (picked.isNotEmpty()) picked = if (f in picked) picked - f else picked + f
                            else if (f.isDirectory) go(f) else if (Archive.isArchive(f)) { picked = setOf(f); dialog = "extract" }
                        }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            val icon = when { f in picked -> Icons.Rounded.CheckCircle; f.isDirectory -> Icons.Rounded.Folder; Archive.isArchive(f) -> Icons.Rounded.FolderZip; else -> Icons.Rounded.Description }
                            Icon(icon, null, Modifier.size(32.dp), tint = if (Archive.isArchive(f)) Color(0xFFD99A2B) else MaterialTheme.colorScheme.primary)
                            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (f.isDirectory) "Folder" else android.text.format.Formatter.formatFileSize(this@MainActivity, f.length()), fontSize = 13.sp, color = Color.Gray)
                            }
                            if (f.isDirectory) Icon(Icons.Rounded.ChevronRight, null, tint = Color.Gray)
                        }
                        if (i != files.lastIndex) HorizontalDivider(Modifier.padding(start = 60.dp), thickness = 0.5.dp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.Center) {
                if (picked.isNotEmpty() && !busy) {
                    TextButton({ dialog = "compress" }) { Text("Kompres") }
                    if (picked.size == 1 && Archive.isArchive(picked.first())) TextButton({ dialog = "extract" }) { Text("Ekstrak") }
                    TextButton({ clip = picked.toList(); moving = false; picked = emptySet() }) { Text("Salin") }
                    TextButton({ clip = picked.toList(); moving = true; picked = emptySet() }) { Text("Pindah") }
                    if (picked.size == 1) TextButton({ dialog = "rename" }) { Text("Ganti nama") }
                    TextButton({ dialog = "delete" }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                } else if (clip.isNotEmpty() && !busy) {
                    TextButton({ clip = emptyList() }) { Text("Batal") }
                    TextButton({
                        val items = clip; val move = moving; val to = dir; clip = emptyList()
                        run("Selesai ditempel") {
                            items.forEach { src ->
                                require(!(to.canonicalPath + "/").startsWith(src.canonicalPath + "/")) { "Folder tujuan ada di dalam sumber" }
                                if (move && src.parentFile == to) return@forEach
                                val target = Archive.unique(File(to, src.name))
                                if (!move || !src.renameTo(target)) {
                                    check(src.copyRecursively(target))
                                    if (move) src.deleteRecursively()
                                }
                            }
                        }
                    }) { Text("Tempel ${clip.size} item di sini") }
                }
            }
        }

        if (dialog.isNotEmpty()) {
            val kind = dialog
            val sel = picked.toList()
            var name by remember { mutableStateOf(if (kind == "rename" || kind == "compress") sel.first().name else "") }
            var password by remember { mutableStateOf("") }
            var format by remember { mutableStateOf("zip") }
            val title = mapOf("folder" to "Folder baru", "rename" to "Ganti nama", "compress" to "Kompres", "extract" to "Ekstrak arsip", "delete" to "Hapus ${sel.size} item?")[kind]!!
            AlertDialog(onDismissRequest = { dialog = ""; if (kind == "extract") picked = emptySet() }, title = { Text(title) },
                text = {
                    Column {
                        if (kind == "delete") Text("Item yang dihapus tidak bisa dikembalikan.")
                        if (kind in listOf("folder", "rename", "compress")) OutlinedTextField(name, { name = it }, label = { Text("Nama") }, singleLine = true)
                        if (kind == "compress") Row { listOf("zip", "7z", "tar.gz").forEach { FilterChip(format == it, { format = it }, { Text(it) }, Modifier.padding(end = 8.dp)) } }
                        if (kind == "extract" || (kind == "compress" && format != "tar.gz")) OutlinedTextField(password, { password = it }, label = { Text("Kata sandi (opsional)") }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                    }
                },
                confirmButton = {
                    TextButton({
                        val valid = name.isNotBlank() && '/' !in name && name != "." && name != ".."
                        if (kind !in listOf("delete", "extract") && !valid) return@TextButton
                        dialog = ""
                        val here = dir
                        when (kind) {
                            "folder" -> run("Folder dibuat") { check(File(here, name).mkdir()) { "Nama sudah dipakai" } }
                            "rename" -> run("Nama diganti") { val t = File(here, name); check(!t.exists() && sel[0].renameTo(t)) { "Nama tidak bisa dipakai" } }
                            "compress" -> run("Arsip dibuat") { Archive.compress(sel, name, format, if (format == "tar.gz") "" else password) }
                            "extract" -> run("Berhasil diekstrak") { Archive.extract(sel[0], password) }
                            "delete" -> run("Dihapus") { sel.forEach { check(it.deleteRecursively()) { "Sebagian item gagal dihapus" } } }
                        }
                    }) { Text(if (kind == "delete") "Hapus" else "Lanjut") }
                },
                dismissButton = { TextButton({ dialog = ""; if (kind == "extract") picked = emptySet() }) { Text("Batal") } })
        }
    }
}
