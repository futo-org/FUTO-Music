package com.futo.music.ui.views.general

import android.app.Activity
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Parcelable
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.core.content.ContextCompat
import com.futo.music.R
import com.futo.music.constructs.Event1
import com.futo.music.dp
import com.futo.music.logging.Logger

class SearchBarView: ConstraintLayout {

    private val _text: EditText;
    private val _root: ConstraintLayout;
    private val _buttonClear: ImageView;

    val onFocusChange = Event1<Boolean>();
    val onChange = Event1<String>();
    val onEnter = Event1<String>();

    var preventRestore: Boolean = false;

    constructor(context: Context, attrs: AttributeSet? = null): super(context, attrs) {
        inflate(context, R.layout.view_search_bar, this);
        _root = findViewById<ConstraintLayout>(R.id.root);
        _text = findViewById(R.id.text_search);
        _buttonClear = findViewById(R.id.button_clear);

        _buttonClear.setOnClickListener {
            _text.text.clear();
            focus();
        }


        val attrArr = context.obtainStyledAttributes(attrs, R.styleable.SearchBarView, 0, 0);
        val background = attrArr.getResourceId(R.styleable.SearchBarView_SearchBarView_background, 0);
        val attrHint = attrArr.getResourceId(R.styleable.SearchBarView_SearchBarView_hint, 0);
        if(attrHint > 0)
            _text.setHint(attrHint);

        if(background > 0)
            setRootBackground(background);
        else
            _root.background = _root.background?.mutate();
        attrArr.recycle();

        _text.onFocusChangeListener = OnFocusChangeListener({ view, focused ->
            updateFocusBackground(focused);
            onFocusChange.emit(focused);
        });

        _text.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) {
                if (event == null || event.action == KeyEvent.ACTION_DOWN)
                    onEnter.emit(getText());
                true;
            }
            else false;
        }

        _text.addTextChangedListener {
            if(it == null)
                return@addTextChangedListener;
            val str = it?.toString() ?: "";
            for (i in it.length - 1 downTo 0) {
                if (it[i] === '\n') {
                    it.delete(i, i + 1)
                    onEnter.emit(str);
                    return@addTextChangedListener;
                }
            }
            onChange.emit(str);

            if(str.length > 0)
                _buttonClear.isVisible = true;
            else
                _buttonClear.isVisible = false;
        }
    }

    fun setRootBackground(id: Int) {
        _root.setBackgroundResource(id);
        _root.background = _root.background?.mutate();
        updateFocusBackground(_text.hasFocus());
    }

    private fun updateFocusBackground(focused: Boolean) {
        (_root.background as? GradientDrawable)?.setStroke(
            if (focused) 1.dp(resources) else 0,
            ContextCompat.getColor(context, R.color.colorPrimary)
        );
    }

    fun clear() {
        _text.setText("");
    }

    fun focus(activity: Activity?) = focus(activity?.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?);
    fun focus(inputManager: InputMethodManager? = null) {
        _text.requestFocus();
        _text.post {
            if (_text.isAttachedToWindow && _text.hasFocus()) {
                val manager = inputManager ?: context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager;
                manager?.showSoftInput(_text, InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }
    fun closeKeyboard(activity: Activity?) = closeKeyboard(activity?.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?);
    fun closeKeyboard(inputManager: InputMethodManager? = null) {
        inputManager?.hideSoftInputFromWindow(_text.windowToken, 0);
        _text.clearFocus();
    }

    public override fun onRestoreInstanceState(state: Parcelable?) {
        Logger.i("Search", "Restoring: ${preventRestore}")
        super.onRestoreInstanceState(if(preventRestore) null else state);
    }

    fun setText(str: String) {
        _text.setText(str);
    }
    fun getText(): String{
        return _text.text.toString();
    }

    fun setSaveState(state: Boolean) {
        _text.isSaveEnabled = state;
    }
}
