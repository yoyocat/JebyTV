package com.remby.tv.ui.common

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.remby.tv.R

class TextInputDialog(
    context: Context,
    private val heading: String,
    private val initial: String,
    private val note: String,
    private val onSave: (String) -> Unit,
) : Dialog(context) {

    private val edit: EditText
    private val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = resources.getDrawable(R.drawable.menu_panel_bg, null)
            setPadding(context.dp(20), context.dp(14), context.dp(20), context.dp(14))
        }

        root.addView(TextView(context).apply {
            text = heading
            setTextColor(resources.getColor(R.color.text_primary, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        edit = EditText(context).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setText(initial)
            setSelection(text.length)
            setTextColor(resources.getColor(R.color.text_primary, null))
            setHintTextColor(resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(context.dp(14), context.dp(8), context.dp(14), context.dp(8))
            background = resources.getDrawable(R.drawable.filter_value_bg, null)
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener { openKeyboard() }
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) openKeyboard() }
        }
        root.addView(edit, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = context.dp(10) })

        root.addView(TextView(context).apply {
            text = note
            setTextColor(resources.getColor(R.color.text_dim, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, context.dp(6), 0, context.dp(8))
        })

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        buttons.addView(button(context, context.getString(R.string.common_cancel)) { dismiss() })
        buttons.addView(button(context, context.getString(R.string.common_save)) {
            onSave(edit.text.toString())
            dismiss()
        })
        root.addView(buttons)

        setContentView(
            root,
            ViewGroup.LayoutParams(context.dp(480), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
    }

    override fun show() {
        super.show()
        edit.post {
            edit.requestFocus()
            openKeyboard()
        }
    }

    private fun openKeyboard() {
        edit.post { imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun button(context: Context, label: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(resources.getColorStateList(R.color.filter_value_text, null))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            background = resources.getDrawable(R.drawable.filter_value_bg, null)
            isFocusable = true
            isClickable = true
            setPadding(context.dp(22), context.dp(9), context.dp(22), context.dp(9))
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = context.dp(8) }
        }
}
