package com.mandarin2cantonese.ime

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import com.mandarin2cantonese.ime.core.Candidate
import com.mandarin2cantonese.ime.core.DictionaryRepository
import com.mandarin2cantonese.ime.core.InputEngine
import com.mandarin2cantonese.ime.core.InputMode
import com.mandarin2cantonese.ime.core.Settings
import com.mandarin2cantonese.ime.ui.KeyboardPanel

class M2cImeService : InputMethodService() {

    private lateinit var dictionary: DictionaryRepository
    private lateinit var engine: InputEngine
    private lateinit var panel: KeyboardPanel
    private var composition = ""
    private var selectionCount = 0
    private var selectedIndex = -1

    override fun onCreate() {
        super.onCreate()
        dictionary = DictionaryRepository(this)
        engine = InputEngine(dictionary)
        engine.mode = Settings.inputMode(this)
        engine.languageMode = Settings.languageMode(this)
        engine.maxCandidates = Settings.candidateCount(this)
    }

    override fun onCreateInputView(): View {
        panel = KeyboardPanel(this)
        panel.onKey = { handleKey(it) }
        panel.onCandidate = { commitCandidate(it) }
        panel.onModeCycle = { cycleMode() }
        panel.onSettings = {
            startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        refresh()
        return panel
    }

    override fun onStartInput(attribute: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        clearComposition()
    }

    override fun onFinishInput() {
        clearComposition()
        super.onFinishInput()
    }

    override fun onCurrentInputMethodSubtypeChanged(subtype: android.view.inputmethod.InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(subtype)
        clearComposition()
    }

    private fun handleKey(key: String) {
        when (key) {
            "BACKSPACE" -> {
                if (composition.isNotEmpty()) {
                    composition = composition.dropLast(1)
                    if (composition.isEmpty()) { selectionCount = 0; selectedIndex = -1 }
                    refresh()
                } else {
                    sendKey(KeyEvent.KEYCODE_DEL)
                }
            }
            "ENTER" -> {
                if (composition.isNotEmpty()) {
                    val state = engine.update(composition)
                    state.candidates.firstOrNull()?.let { commitCandidate(it, 0, state) }
                        ?: run { sendKey(KeyEvent.KEYCODE_ENTER); clearComposition() }
                } else {
                    sendKey(KeyEvent.KEYCODE_ENTER)
                }
            }
            " " -> {
                if (composition.isNotEmpty()) {
                    val state = engine.update(composition)
                    state.candidates.firstOrNull()?.let { commitCandidate(it, 0, state) } ?: commitText(" ")
                } else commitText(" ")
            }
            else -> {
                if (key.length == 1 && key[0].isDigit() && composition.isNotEmpty() && engine.mode != InputMode.NINE_GRID_FULL && engine.mode != InputMode.STROKE) {
                    val index = key[0] - '1'
                    val state = engine.update(composition)
                    if (index in state.candidates.indices) {
                        commitCandidate(state.candidates[index], index, state)
                        return
                    }
                }
                if (isCompositionKey(key)) {
                    composition += key.lowercase()
                    refresh()
                } else {
                    commitText(key)
                }
            }
        }
    }

    private fun isCompositionKey(key: String): Boolean = when (engine.mode) {
        InputMode.QWERTY_FULL, InputMode.QWERTY_SHUANG -> key.length == 1 && (key[0].isLetter() || key[0] in "';")
        InputMode.NINE_GRID_FULL -> key.length == 1 && (key[0].isDigit() || key[0].isLetter())
        InputMode.STROKE -> key.length == 1 && key[0] in '1'..'5'
    }

    private fun commitCandidate(candidate: Candidate, index: Int = -1, state: com.mandarin2cantonese.ime.core.InputState = engine.update(composition)) {
        val text = candidate.display(Settings.variant(this))
        commitText(text)
        composition = engine.remainingAfterCommit(composition, state, candidate)
        selectionCount++
        selectedIndex = if (index >= 0) index else state.candidates.indexOfFirst { it.id == candidate.id && it.text == candidate.text }
        if (composition.isEmpty()) {
            if (selectionCount == 1 && !candidate.stroke) {
                if (selectedIndex > 0 && candidate.id != 0L) {
                    dictionary.promoteSingleChoice(candidate.id, state.decoded, engine.languageMode.value)
                } else if (candidate.text.length >= 2 && state.decoded.length >= 2) {
                    dictionary.addUserWord(candidate.text, state.decoded)
                }
            }
            selectionCount = 0
            selectedIndex = -1
            clearComposing()
        }
        refresh()
    }

    private fun sendKey(code: Int) {
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun commitText(text: String) {
        currentInputConnection?.commitText(text, 1)
        clearComposing()
    }

    private fun clearComposition() {
        composition = ""
        selectionCount = 0
        selectedIndex = -1
        clearComposing()
        if (::panel.isInitialized) refresh()
    }

    private fun clearComposing() {
        currentInputConnection?.finishComposingText()
    }

    private fun cycleMode() {
        val modes = InputMode.entries
        val next = modes[(modes.indexOf(engine.mode) + 1) % modes.size]
        engine.mode = next
        Settings.put(this, Settings.KEY_MODE, next.id)
        clearComposition()
    }

    private fun refresh() {
        if (!::panel.isInitialized) return
        engine.languageMode = Settings.languageMode(this)
        engine.maxCandidates = Settings.candidateCount(this)
        val state = engine.update(composition)
        panel.render(engine.mode, state.candidates, composition)
        if (composition.isEmpty()) currentInputConnection?.finishComposingText()
        else currentInputConnection?.setComposingText(composition, 1)
    }
}
