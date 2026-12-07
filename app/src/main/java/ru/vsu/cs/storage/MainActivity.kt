package ru.vsu.cs.storage

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.ArrayAdapter
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vsu.cs.storage.databinding.ActivityMainBinding
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class MainActivity : ComponentActivity() {
    private lateinit var binding: ActivityMainBinding
    private val savedFiles by lazy { File(filesDir, "saved_files") }
    private val selectedFileName get() = binding.savedFiles.selectedItem as? String

    private val pickFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importFile(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.saveText.setOnClickListener { saveText() }
        binding.importFile.setOnClickListener { pickFile.launch("*/*") }
        binding.readFile.setOnClickListener { selectedFileName?.let(::readFile) }
        binding.openFile.setOnClickListener { selectedFileName?.let(::openFile) }
        runFileOperation { refreshFiles(savedInstanceState?.getString("selectedFileName")) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selectedFileName", selectedFileName)
        super.onSaveInstanceState(outState)
    }

    private fun saveText() {
        val name = binding.fileName.text.toString().trim()
        if (name.isEmpty() || name == "." || name == ".." ||
            name.any { it == '/' || it == '\\' || it.isISOControl() }
        ) {
            binding.fileName.error = getString(R.string.invalid_file_name)
            return
        }
        val text = binding.fileText.text.toString()
        runFileOperation {
            withContext(Dispatchers.IO) {
                text.byteInputStream().use { writeFile(name, it) }
            }
            refreshFiles(name)
            binding.status.text = getString(R.string.file_saved, name)
        }
    }

    private fun importFile(uri: Uri) = runFileOperation {
        val name = withContext(Dispatchers.IO) {
            val displayName = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            val safeName = displayName.orEmpty().map {
                if (it == '/' || it == '\\' || it.isISOControl()) '_' else it
            }.joinToString("").trim().takeIf { it.isNotEmpty() && it != "." && it != ".." } ?: "file"

            val input = contentResolver.openInputStream(uri) ?: throw IOException("Input stream is unavailable")
            input.use { writeFile(safeName, it) }
            safeName
        }
        refreshFiles(name)
        binding.status.text = getString(R.string.file_saved, name)
    }

    private fun writeFile(name: String, input: InputStream) {
        savedFiles.mkdirs()
        // В списке появляется только полностью записанный файл.
        val temp = File.createTempFile("save-", ".tmp", cacheDir)
        try {
            temp.outputStream().use { output -> input.copyTo(output) }
            Files.move(
                temp.toPath(), File(savedFiles, name).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temp.delete()
        }
    }

    private suspend fun refreshFiles(selected: String?) {
        val names = withContext(Dispatchers.IO) {
            savedFiles.listFiles().orEmpty().filter { it.isFile }.map { it.name }.sorted()
        }
        binding.savedFiles.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        val selectedIndex = selected?.let(names::indexOf) ?: 0
        binding.savedFiles.setSelection(selectedIndex.coerceAtLeast(0))
    }

    private fun readFile(name: String) = runFileOperation {
        val (size, sample) = withContext(Dispatchers.IO) {
            val file = File(savedFiles, name)
            val bytes = ByteArray(4096)
            val count = file.inputStream().buffered().use { input ->
                var total = 0
                while (total < bytes.size) {
                    val read = input.read(bytes, total, bytes.size - total)
                    if (read < 0) break
                    total += read
                }
                total
            }
            file.length() to bytes.copyOf(count)
        }
        val text = sample.decodeToString()
        val isText = text.dropLast(if (size > sample.size) 1 else 0).none {
            it == '\uFFFD' || (it.isISOControl() && it !in "\r\n\t")
        }

        binding.status.text = getString(R.string.file_read, name, size)
        binding.preview.text = when {
            sample.isEmpty() -> getString(R.string.empty_file)
            isText && size > sample.size -> getString(R.string.text_preview, text)
            isText -> text
            else -> {
                val hex = sample.take(32).joinToString(" ") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
                getString(R.string.binary_preview, hex)
            }
        }
    }

    private fun openFile(name: String) {
        val file = File(savedFiles, name)
        val uri = FileProvider.getUriForFile(this, "${packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, contentResolver.getType(uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            binding.status.setText(R.string.no_viewer)
        }
    }

    private fun runFileOperation(action: suspend () -> Unit) {
        setBusy(true)
        binding.preview.text = ""
        lifecycleScope.launch {
            try {
                action()
            } catch (_: IOException) {
                binding.status.setText(R.string.file_error)
            } catch (_: SecurityException) {
                binding.status.setText(R.string.file_error)
            } finally {
                setBusy(false)
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        val hasFiles = selectedFileName != null
        binding.saveText.isEnabled = !busy
        binding.importFile.isEnabled = !busy
        binding.savedFiles.isEnabled = !busy && hasFiles
        binding.readFile.isEnabled = !busy && hasFiles
        binding.openFile.isEnabled = !busy && hasFiles
    }
}
