package com.qvoste.qtalk.ui.calls.model

import java.util.prefs.Preferences

class PreferencesUiPreferencesStore(
    private val preferences: Preferences = Preferences.userRoot().node("com/qvoste/qtalk/ui")
) : UiPreferencesStore {
    override fun autoPinOwnDepartment(): Boolean = preferences.getBoolean("autoPinOwnDepartment", true)

    override fun saveAutoPinOwnDepartment(value: Boolean) {
        preferences.putBoolean("autoPinOwnDepartment", value)
        preferences.flush()
    }
}
