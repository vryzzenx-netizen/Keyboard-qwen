package ru.liquidglass.keyboard

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import java.util.function.Consumer

class GlassKeyboardService : InputMethodService(), KeyboardView.Sink {

    private var view: KeyboardView? = null
    private var blurListener: Consumer<Boolean>? = null

    override fun onCreateInputView(): View {
        window.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.attributes = w.attributes.apply {
                dimAmount = 0f
                flags = flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            }
        }
        val v = KeyboardView(this)
        v.sink = this
        view = v
        return v
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyBlur()
        val caps = (currentInputConnection?.getCursorCapsMode(
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        ) ?: 0) != 0
        view?.configureForField(info, caps)
    }

    private fun applyBlur() {
        if (Build.VERSION.SDK_INT < 31) {
            view?.setBackdropBlur(false)
            return
        }
        val w = window.window ?: return
        val wm = getSystemService(WindowManager::class.java)
        val radiusPx = (Prefs(this).blur * resources.displayMetrics.density).toInt()
        val lp = w.attributes
        lp.flags = if (radiusPx > 0)
            lp.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        else
            lp.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        lp.blurBehindRadius = radiusPx
        w.attributes = lp
        view?.setBackdropBlur(radiusPx > 0 && wm.isCrossWindowBlurEnabled)
        if (blurListener == null) {
            val l = Consumer<Boolean> { enabled ->
                view?.setBackdropBlur(enabled && Prefs(this).blur > 0)
            }
            blurListener = l
            wm.addCrossWindowBlurEnabledListener(
                ContextCompat.getMainExecutor(this), l
            )
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onFinishInputView(finishingInput: Boolean) {
        view?.pause()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 31) {
            blurListener?.let {
                getSystemService(WindowManager::class.java)
                    .removeCrossWindowBlurEnabledListener(it)
            }
        }
        view?.pause()
        super.onDestroy()
    }

    override fun text(s: String) {
        currentInputConnection?.commitText(s, 1)
    }

    override fun backspace() {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
    }

    override fun deleteBack(n: Int) {
        currentInputConnection?.deleteSurroundingTextInCodePoints(n, 0)
    }

    override fun enter(action: Int) {
        val ic = currentInputConnection ?: return
        val ei = currentInputEditorInfo
        val multiline = ei != null &&
            ei.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        val noEnter = ei != null &&
            ei.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (!multiline && !noEnter &&
            action != EditorInfo.IME_ACTION_NONE &&
            action != EditorInfo.IME_ACTION_UNSPECIFIED
        ) {
            sendDefaultEditorAction(true)
        } else {
            ic.commitText("\n", 1)
        }
    }

    override fun cursor(dir: Int) {
        val ic = currentInputConnection ?: return
        val code = if (dir < 0)
            KeyEvent.KEYCODE_DPAD_LEFT
        else
            KeyEvent.KEYCODE_DPAD_RIGHT
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    override fun beforeCursor(n: Int): String =
        currentInputConnection?.getTextBeforeCursor(n, 0)?.toString() ?: ""

    override fun capsWanted(): Boolean =
        (currentInputConnection?.getCursorCapsMode(
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        ) ?: 0) != 0

    override fun settings() {
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun hide() {
        requestHideSelf(0)
    }

    override fun pickIme() {
        try {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .showInputMethodPicker()
        } catch (_: Exception) {
            switchToNextInputMethod(false)
        }
    }
}