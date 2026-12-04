package com.futo.music.fragments.top

import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.lifecycle.lifecycleScope
import com.futo.music.R
import com.futo.music.fragments.main.MainFragment
import com.futo.music.fragments.main.NotificationOverlayView
import com.futo.music.fragments.main.SettingsFragment
import com.futo.music.states.StateApp
import com.futo.music.states.StateAnnouncement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GeneralTopBarFragment : TopFragment() {

    private var _buttonNotifs: ConstraintLayout? = null;
    private var _buttonNotifIcon: ImageView? = null;
    private var _buttonNotifCount: TextView? = null;

    private var _buttonSettings: ConstraintLayout? = null;
    private var _buttonSettingsIcon: ImageView? = null;

    private var _textTitle: TextView? = null;

    private var _title: String = "";

    private var _titleLongPress: (()->Unit)? = null;

    init {
        StateAnnouncement.instance.onAnnouncementChanged.subscribe {
            lifecycleScope?.launch(Dispatchers.Main) {
                updateNotifCount();
            }
        }
    }

    fun setTitleLongPress(handler: (()->Unit)?) {
        _titleLongPress = handler;
        if(handler == null)
            _textTitle?.setOnLongClickListener { return@setOnLongClickListener false};
        else
            _textTitle?.setOnLongClickListener { handler!!(); return@setOnLongClickListener true };
    }

    fun updateNotifCount() {
        val currentAnnouncements = StateAnnouncement.instance.getVisibleAnnouncements();
        if(currentAnnouncements.any())
            _buttonNotifCount?.let {
                it.text = currentAnnouncements.size.toString();
                it.visibility = View.VISIBLE;
            }
        else
            _buttonNotifCount?.let {
                it.text = currentAnnouncements.size.toString();
                it.visibility = View.GONE;
            }
    }

    override fun onShown(parameter: Any?) {

        if(currentMain is NotificationOverlayView.Frag) {
            _buttonNotifIcon?.setImageResource(R.drawable.ic_notifications_filled)
        }
        else {
            _buttonNotifIcon?.setImageResource(R.drawable.ic_notifications)
        }

    }
    override fun onHide() {

    }

    override fun onShowFragment(frag: MainFragment) {
        super.onShowFragment(frag);
        _title = frag.fragmentTitle ?: "";
        _textTitle?.let {
            it.text = _title;
        }
    }

    fun setTitle(title: String) {
        _title = title;
        _textTitle?.let {
            it.text = _title;
        }
    }


    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val view = inflater.inflate(R.layout.fragment_overview_top_bar, container, false);

        _textTitle = view.findViewById(R.id.text_title)
        _buttonNotifs = view.findViewById(R.id.button_notifs);
        _buttonNotifIcon = view.findViewById(R.id.button_notifs_icon);
        _buttonNotifCount = view.findViewById(R.id.button_notifs_count);
        view.findViewById<View>(R.id.button_files).setOnClickListener { StateApp.instance.activity()?.toggleFiles(); }
        _buttonSettings = view.findViewById(R.id.button_settings);
        _buttonSettingsIcon = view.findViewById(R.id.button_settings_icon);

        if(_titleLongPress != null)
            _textTitle?.setOnLongClickListener { _titleLongPress?.invoke(); return@setOnLongClickListener true };

        _textTitle?.let {
            it.text = _title;
        }

        _buttonNotifs?.setOnClickListener {
            if(currentMain is NotificationOverlayView.Frag)
                closeSegment();
            else
                navigate<NotificationOverlayView.Frag>();
        }

        _buttonSettings?.setOnClickListener {
            if(currentMain is SettingsFragment)
                closeSegment();
            else
                navigate<SettingsFragment>();
        }

        updateNotifCount();

        return view;
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _textTitle = null;
    }
}