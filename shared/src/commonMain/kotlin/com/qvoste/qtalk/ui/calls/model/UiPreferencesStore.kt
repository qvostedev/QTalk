package com.qvoste.qtalk.ui.calls.model

interface UiPreferencesStore {
    fun autoPinOwnDepartment(): Boolean

    fun saveAutoPinOwnDepartment(value: Boolean)
}

class InMemoryUiPreferencesStore(private var autoPinOwnDepartment: Boolean = true) : UiPreferencesStore {
    override fun autoPinOwnDepartment(): Boolean = autoPinOwnDepartment

    override fun saveAutoPinOwnDepartment(value: Boolean) {
        autoPinOwnDepartment = value
    }
}
