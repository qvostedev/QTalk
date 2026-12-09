package com.qvoste.qtalk.ui.calls.model

import java.util.prefs.Preferences

class PreferencesPresenceStatusStore(
    private val preferences: Preferences = Preferences.userRoot().node("com/qvoste/qtalk/presence")
) : PresenceStatusStore {
    override fun load(): EmployeeStatus? = preferences.get("manualStatus", "")
        .takeIf(String::isNotBlank)
        ?.let { stored -> EmployeeStatus.entries.firstOrNull { it.name == stored } }

    override fun save(status: EmployeeStatus?) {
        if (status == null) preferences.remove("manualStatus") else preferences.put("manualStatus", status.name)
        preferences.flush()
    }
}
