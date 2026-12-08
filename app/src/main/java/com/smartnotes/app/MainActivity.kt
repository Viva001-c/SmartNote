package com.smartnotes.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.Layout
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.*
import android.view.Gravity
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var editor: EditText
    private lateinit var titleInput: EditText

    private var speechRecognizer: SpeechRecognizer? = null
    private var photoUri: Uri? = null

    // --- Undo / redo stacks: we snapshot the editor's formatted text on each change ---
    private val undoStack = ArrayDeque<CharSequence>()
    private val redoStack = ArrayDeque<CharSequence>()
    private var suppressHistory = false
    private val MAX_HISTORY = 50

    private val REQ_AUDIO = 101
    private val REQ_CAMERA = 102
    private val REQ_TAKE_PHOTO = 201
    private val REQ_PICK_IMAGE = 202
    private val REQ_CREATE_DOC = 301

    private var pendingExportTitle = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        editor = findViewById(R.id.editor)
        titleInput = findViewById(R.id.titleInput)

        setupFormattingButtons()
        setupBottomButtons()
        setupHistoryTracking()
    }

    // ---------------------------------------------------------------------
    // Undo / Redo
    // ---------------------------------------------------------------------

    private fun setupHistoryTracking() {
        pushHistory() // initial empty state
        editor.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!suppressHistory) pushHistory()
            }
        })
    }

    private fun pushHistory() {
        val snapshot = SpannableStringBuilder(editor.text)
        if (undoStack.isNotEmpty() && undoStack.last().toString() == snapshot.toString()) return
        undoStack.addLast(snapshot)
        if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun undo() {
        if (undoStack.size < 2) {
            toast("Nothing to undo")
            return
        }
        redoStack.addLast(undoStack.removeLast())
        val prev = undoStack.last()
        suppressHistory = true
        editor.text = SpannableStringBuilder(prev)
        editor.setSelection(editor.text.length)
        suppressHistory = false
    }

    private fun redo() {
        if (redoStack.isEmpty()) {
            toast("Nothing to redo")
            return
        }
        val next = redoStack.removeLast()
        undoStack.addLast(next)
        suppressHistory = true
        editor.text = SpannableStringBuilder(next)
        editor.setSelection(editor.text.length)
        suppressHistory = false
    }

    // ---------------------------------------------------------------------
    // Formatting toolbar
    // ---------------------------------------------------------------------

    private fun selectionOrWarn(): Pair<Int, Int>? {
        val start = editor.selectionStart
        val end = editor.selectionEnd
        if (start < 0 || end < 0 || start == end) {
            toast("Select some text first")
            return null
        }
        return Pair(minOf(start, end), maxOf(start, end))
    }

    private fun lineBounds(): Pair<Int, Int> {
        val cursor = editor.selectionStart.coerceAtLeast(0)
        val text = editor.text.toString()
        var lineStart = text.lastIndexOf('\n', (cursor - 1).coerceAtLeast(0))
        lineStart = if (lineStart == -1) 0 else lineStart + 1
        var lineEnd = text.indexOf('\n', cursor)
        if (lineEnd == -1) lineEnd = text.length
        return Pair(lineStart, lineEnd)
    }

    private fun setupFormattingButtons() {
        findViewById<android.widget.Button>(R.id.btnBold).setOnClickListener {
            toggleStyle(Typeface.BOLD)
        }
        findViewById<android.widget.Button>(R.id.btnItalic).setOnClickListener {
            toggleStyle(Typeface.ITALIC)
        }
        findViewById<android.widget.Button>(R.id.btnUnderline).setOnClickListener {
            val (s, e) = selectionOrWarn() ?: return@setOnClickListener
            editor.text.setSpan(UnderlineSpan(), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<android.widget.Button>(R.id.btnStrike).setOnClickListener {
            val (s, e) = selectionOrWarn() ?: return@setOnClickListener
            editor.text.setSpan(StrikethroughSpan(), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<android.widget.Button>(R.id.btnSizeUp).setOnClickListener {
            val (s, e) = selectionOrWarn() ?: return@setOnClickListener
            editor.text.setSpan(RelativeSizeSpan(1.25f), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<android.widget.Button>(R.id.btnSizeDown).setOnClickListener {
            val (s, e) = selectionOrWarn() ?: return@setOnClickListener
            editor.text.setSpan(RelativeSizeSpan(0.8f), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<android.widget.Button>(R.id.btnTextColor).setOnClickListener {
            showColorPicker { color ->
                val (s, e) = selectionOrWarn() ?: return@showColorPicker
                editor.text.setSpan(ForegroundColorSpan(color), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        findViewById<android.widget.Button>(R.id.btnHighlight).setOnClickListener {
            val (s, e) = selectionOrWarn() ?: return@setOnClickListener
            editor.text.setSpan(BackgroundColorSpan(Color.YELLOW), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        findViewById<android.widget.Button>(R.id.btnAlignLeft).setOnClickListener { setAlignment(Layout.Alignment.ALIGN_NORMAL) }
        findViewById<android.widget.Button>(R.id.btnAlignCenter).setOnClickListener { setAlignment(Layout.Alignment.ALIGN_CENTER) }
        findViewById<android.widget.Button>(R.id.btnAlignRight).setOnClickListener { setAlignment(Layout.Alignment.ALIGN_OPPOSITE) }

        findViewById<android.widget.Button>(R.id.btnH1).setOnClickListener { applyHeading(1.6f) }
        findViewById<android.widget.Button>(R.id.btnH2).setOnClickListener { applyHeading(1.3f) }

        findViewById<android.widget.Button>(R.id.btnBullet).setOnClickListener { applyBullet() }
        findViewById<android.widget.Button>(R.id.btnNumber).setOnClickListener { applyNumbered() }

        findViewById<android.widget.Button>(R.id.btnIndentIn).setOnClickListener { indent(1) }
        findViewById<android.widget.Button>(R.id.btnIndentOut).setOnClickListener { indent(-1) }

        findViewById<android.widget.Button>(R.id.btnLineSpacing).setOnClickListener { cycleLineSpacing() }

        findViewById<android.widget.Button>(R.id.btnUndo).setOnClickListener { undo() }
        findViewById<android.widget.Button>(R.id.btnRedo).setOnClickListener { redo() }

        findViewById<android.widget.Button>(R.id.btnFind).setOnClickListener { showFindReplaceDialog() }
        findViewById<android.widget.Button>(R.id.btnWordCount).setOnClickListener { showWordCount() }

        findViewById<android.widget.Button>(R.id.btnInsertImage).setOnClickListener { pickImage() }
        findViewById<android.widget.Button>(R.id.btnInsertTable).setOnClickListener { showInsertTableDialog() }
    }

    private fun toggleStyle(style: Int) {
        val (s, e) = selectionOrWarn() ?: return
        editor.text.setSpan(StyleSpan(style), s, e, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun setAlignment(alignment: Layout.Alignment) {
        val (lineStart, lineEnd) = lineBounds()
        val existing = editor.text.getSpans(lineStart, lineEnd, AlignmentSpan.Standard::class.java)
        for (span in existing) editor.text.removeSpan(span)
        editor.text.setSpan(AlignmentSpan.Standard(alignment), lineStart, lineEnd.coerceAtLeast(lineStart + 1).coerceAtMost(editor.text.length), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun applyHeading(scale: Float) {
        val (lineStart, lineEnd) = lineBounds()
        if (lineEnd <= lineStart) return
        editor.text.setSpan(RelativeSizeSpan(scale), lineStart, lineEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        editor.text.setSpan(StyleSpan(Typeface.BOLD), lineStart, lineEnd, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun applyBullet() {
        val (lineStart, lineEnd) = lineBounds()
        editor.text.setSpan(BulletSpan(24), lineStart, lineEnd.coerceAtLeast(lineStart + 1).coerceAtMost(editor.text.length), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun applyNumbered() {
        val (lineStart, lineEnd) = lineBounds()
        // Count how many numbered lines precede this one to continue the sequence
        val textBefore = editor.text.toString().substring(0, lineStart)
        val priorNumbers = editor.text.getSpans(0, lineStart, ListNumberSpan::class.java).size
        editor.text.setSpan(ListNumberSpan(priorNumbers + 1), lineStart, lineEnd.coerceAtLeast(lineStart + 1).coerceAtMost(editor.text.length), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun indent(direction: Int) {
        val (lineStart, lineEnd) = lineBounds()
        val existing = editor.text.getSpans(lineStart, lineEnd, LeadingMarginSpan.Standard::class.java)
        var currentLevel = 0
        for (span in existing) {
            editor.text.removeSpan(span)
        }
        currentLevel = (currentLevel + direction).coerceAtLeast(0)
        if (currentLevel > 0) {
            editor.text.setSpan(LeadingMarginSpan.Standard(currentLevel * 60), lineStart, lineEnd.coerceAtLeast(lineStart + 1).coerceAtMost(editor.text.length), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private var lineSpacingLevel = 0
    private fun cycleLineSpacing() {
        lineSpacingLevel = (lineSpacingLevel + 1) % 3
        val extra = when (lineSpacingLevel) {
            0 -> 0f
            1 -> 12f
            else -> 24f
        }
        editor.setLineSpacing(extra, 1.0f)
        toast("Line spacing: ${listOf("normal", "1.5x", "2x")[lineSpacingLevel]}")
    }

    private fun showColorPicker(onPicked: (Int) -> Unit) {
        val colors = linkedMapOf(
            "Black" to Color.BLACK, "Red" to Color.RED, "Blue" to Color.BLUE,
            "Green" to Color.rgb(0, 128, 0), "Orange" to Color.rgb(255, 140, 0), "Purple" to Color.rgb(128, 0, 128)
        )
        AlertDialog.Builder(this)
            .setTitle("Pick a color")
            .setItems(colors.keys.toTypedArray()) { _, which ->
                onPicked(colors.values.toList()[which])
            }
            .show()
    }

    // ---------------------------------------------------------------------
    // Find & Replace
    // ---------------------------------------------------------------------

    private fun showFindReplaceDialog() {
        val layout = android.widget.LinearLayout(this)
        layout.orientation = android.widget.LinearLayout.VERTICAL
        layout.setPadding(40, 20, 40, 20)
        val findBox = EditText(this).apply { hint = "Find" }
        val replaceBox = EditText(this).apply { hint = "Replace with" }
        layout.addView(findBox)
        layout.addView(replaceBox)

        AlertDialog.Builder(this)
            .setTitle("Find & Replace")
            .setView(layout)
            .setPositiveButton("Replace All") { _, _ ->
                val find = findBox.text.toString()
                val replace = replaceBox.text.toString()
                if (find.isEmpty()) return@setPositiveButton
                val newText = editor.text.toString().replace(find, replace)
                val count = editor.text.toString().split(find).size - 1
                editor.setText(newText)
                toast("Replaced $count occurrence(s)")
            }
            .setNeutralButton("Find Next") { _, _ ->
                val find = findBox.text.toString()
                if (find.isEmpty()) return@setNeutralButton
                val from = editor.selectionEnd.coerceAtLeast(0)
                var idx = editor.text.toString().indexOf(find, from)
                if (idx == -1) idx = editor.text.toString().indexOf(find) // wrap around
                if (idx == -1) {
                    toast("Not found")
                } else {
                    editor.setSelection(idx, idx + find.length)
                    editor.requestFocus()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showWordCount() {
        val text = editor.text.toString().trim()
        val words = if (text.isEmpty()) 0 else text.split(Regex("\\s+")).size
        val chars = editor.text.toString().length
        toast("Words: $words   Characters: $chars")
    }

    // ---------------------------------------------------------------------
    // Insert image
    // ---------------------------------------------------------------------

    private fun pickImage() {
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
        startActivityForResult(intent, REQ_PICK_IMAGE)
    }

    private fun insertImageAtCursor(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: return
            val bitmap = BitmapFactory.decodeStream(input)
            input.close()
            val maxWidth = editor.width.takeIf { it > 0 } ?: 800
            val scale = maxWidth.toFloat() / bitmap.width
            val scaled = android.graphics.Bitmap.createScaledBitmap(
                bitmap, maxWidth, (bitmap.height * scale).toInt(), true
            )
            val drawable = android.graphics.drawable.BitmapDrawable(resources, scaled)
            drawable.setBounds(0, 0, scaled.width, scaled.height)
            val cursor = editor.selectionStart.coerceAtLeast(0)
            val sb = SpannableStringBuilder(editor.text)
            sb.insert(cursor, "\uFFFC\n")
            sb.setSpan(ImageSpan(drawable), cursor, cursor + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            editor.text = sb
            editor.setSelection((cursor + 2).coerceAtMost(editor.text.length))
        } catch (e: Exception) {
            toast("Could not insert image: ${e.message}")
        }
    }

    // ---------------------------------------------------------------------
    // Insert table (stored as tab-separated text between markers; rendered
    // as a real Word table on export)
    // ---------------------------------------------------------------------

    private fun showInsertTableDialog() {
        val layout = android.widget.LinearLayout(this)
        layout.orientation = android.widget.LinearLayout.VERTICAL
        layout.setPadding(40, 20, 40, 20)
        val rowsBox = EditText(this).apply { hint = "Rows (e.g. 3)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val colsBox = EditText(this).apply { hint = "Columns (e.g. 2)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        layout.addView(rowsBox)
        layout.addView(colsBox)

        AlertDialog.Builder(this)
            .setTitle("Insert Table")
            .setView(layout)
            .setPositiveButton("Insert") { _, _ ->
                val rows = rowsBox.text.toString().toIntOrNull() ?: 2
                val cols = colsBox.text.toString().toIntOrNull() ?: 2
                insertTable(rows.coerceIn(1, 20), cols.coerceIn(1, 10))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun insertTable(rows: Int, cols: Int) {
        val cursor = editor.selectionStart.coerceAtLeast(0)
        val sb = StringBuilder("\n⟦TABLE⟧\n")
        for (r in 0 until rows) {
            sb.append(List(cols) { "Cell" }.joinToString("\t"))
            sb.append("\n")
        }
        sb.append("⟦/TABLE⟧\n")
        editor.text.insert(cursor, sb.toString())
        toast("Table inserted below the cursor — fill it in like a grid")
    }

    // ---------------------------------------------------------------------
    // Speech to text
    // ---------------------------------------------------------------------

    private fun setupBottomButtons() {
        findViewById<android.widget.Button>(R.id.btnMic).setOnClickListener { startVoiceInput() }
        findViewById<android.widget.Button>(R.id.btnScan).setOnClickListener { startScan() }
        findViewById<android.widget.Button>(R.id.btnExport).setOnClickListener { startExport() }
    }

    private fun startVoiceInput() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Speech recognition isn't available on this device")
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) // uses the on-device language pack if downloaded
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { toast("Listening...") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                toast("Couldn't hear that, try again")
            }
            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    val cursor = editor.selectionStart.coerceAtLeast(0)
                    editor.text.insert(cursor, "$text ")
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer?.startListening(intent)
    }

    // ---------------------------------------------------------------------
    // Handwriting / printed text scan (camera + on-device ML Kit OCR)
    // ---------------------------------------------------------------------

    private fun startScan() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.CAMERA), REQ_CAMERA)
            return
        }
        val photoFile = File(cacheDir, "scan_${System.currentTimeMillis()}.jpg")
        photoUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
        val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(android.provider.MediaStore.EXTRA_OUTPUT, photoUri)
        }
        if (intent.resolveActivity(packageManager) != null) {
            startActivityForResult(intent, REQ_TAKE_PHOTO)
        } else {
            toast("No camera app found")
        }
    }

    private fun runOcr(uri: Uri) {
        try {
            val input = com.google.mlkit.vision.common.InputImage.fromFilePath(this, uri)
            val recognizer = com.google.mlkit.vision.text.TextRecognition.getClient(
                com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS
            )
            recognizer.process(input)
                .addOnSuccessListener { result ->
                    val text = result.text
                    if (text.isBlank()) {
                        toast("No text found in the photo")
                    } else {
                        val cursor = editor.selectionStart.coerceAtLeast(0)
                        editor.text.insert(cursor, "$text\n")
                    }
                }
                .addOnFailureListener {
                    toast("Scan failed: ${it.message}")
                }
        } catch (e: Exception) {
            toast("Scan failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------------
    // Export to .docx
    // ---------------------------------------------------------------------

    private fun startExport() {
        pendingExportTitle = titleInput.text.toString().ifBlank { "Untitled Document" }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            putExtra(Intent.EXTRA_TITLE, "$pendingExportTitle.docx")
        }
        startActivityForResult(intent, REQ_CREATE_DOC)
    }

    private fun writeDocx(uri: Uri) {
        try {
            val out: OutputStream? = contentResolver.openOutputStream(uri)
            if (out == null) {
                toast("Could not open file for writing")
                return
            }
            DocxExporter.export(this, pendingExportTitle, SpannableStringBuilder(editor.text), out)
            out.close()
            toast("Saved! Open it in Microsoft Word.")
        } catch (e: Exception) {
            toast("Export failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------------------
    // Activity results & permissions
    // ---------------------------------------------------------------------

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK) return
        when (requestCode) {
            REQ_TAKE_PHOTO -> photoUri?.let { runOcr(it) }
            REQ_PICK_IMAGE -> data?.data?.let { insertImageAtCursor(it) }
            REQ_CREATE_DOC -> data?.data?.let { writeDocx(it) }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            when (requestCode) {
                REQ_AUDIO -> startVoiceInput()
                REQ_CAMERA -> startScan()
            }
        } else {
            toast("Permission needed for this feature")
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
    }
}
