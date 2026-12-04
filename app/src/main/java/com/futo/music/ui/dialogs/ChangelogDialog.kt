package com.futo.music.ui.dialogs

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import com.futo.music.R
import kotlin.math.roundToInt

class ChangelogDialog(
    context: Context,
    private val version: Int,
    private val changelog: String,
    private val onUpdate: (() -> Unit)? = null
) : AlertDialog(context) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_changelog);
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT));

        findViewById<TextView>(R.id.changelog_title).setText(
            if (onUpdate == null) R.string.changelog_title else R.string.changelog_update_available);
        findViewById<TextView>(R.id.changelog_version).text = context.getString(R.string.changelog_version, version);
        bindChangelog();
        findViewById<TextView>(R.id.changelog_close).apply {
            setOnClickListener { dismiss(); }
            if (onUpdate != null)
                setBackgroundResource(0);
        }
        findViewById<TextView>(R.id.changelog_update).apply {
            isVisible = onUpdate != null;
            setOnClickListener {
                dismiss();
                onUpdate?.invoke();
            }
        }
    }

    override fun onStart() {
        super.onStart();
        val density = context.resources.displayMetrics.density;
        val configuration = context.resources.configuration;
        val width = (minOf(configuration.screenWidthDp - 32, 600) * density).roundToInt();
        val height = (configuration.screenHeightDp * density * 0.85f).roundToInt();
        window?.setLayout(width, height);
    }

    private fun bindChangelog() {
        val plainText = findViewById<TextView>(R.id.changelog_body);
        val lines = changelog.lineSequence().filter { it.isNotBlank() }.toList();
        val pattern = Regex("^[\\t ]*(?:[-*•][\\t ]+)?(FEATURE|IMPROVE(?:MENT)?|FIX|HOTFIX|OTHER):[\\t ]+(.+)$", RegexOption.IGNORE_CASE);
        val entries = lines.map { pattern.matchEntire(it) };
        if (entries.isEmpty() || entries.any { it == null || it.groupValues[2].isBlank() }) {
            plainText.text = changelog.takeIf { it.isNotBlank() } ?: context.getString(R.string.changelog_empty);
            return;
        }

        plainText.isVisible = false;
        val container = findViewById<LinearLayout>(R.id.changelog_entries);
        val density = context.resources.displayMetrics.density;
        for ((index, entry) in entries.withIndex()) {
            val match = entry ?: continue;
            val type = match.groupValues[1].uppercase(java.util.Locale.ROOT);
            val color = context.getColor(when (type) {
                "FEATURE" -> R.color.changelog_feature;
                "IMPROVE", "IMPROVEMENT" -> R.color.changelog_improve;
                "FIX", "HOTFIX" -> R.color.changelog_fix;
                else -> R.color.gray_ac;
            });
            val view = LayoutInflater.from(context).inflate(R.layout.dialog_changelog_entry, container, false);
            val label = if (type == "IMPROVEMENT") "IMPROVE" else type;
            val text = SpannableString("$label ${match.groupValues[2].trim()}");
            text.setSpan(ChangelogTypeSpan(color, density), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            view.findViewById<TextView>(R.id.changelog_entry_text).text = text;
            (view.layoutParams as LinearLayout.LayoutParams).bottomMargin =
                if (index < entries.lastIndex) (4 * density).roundToInt() else 0;
            container.addView(view);
        }
    }
}
