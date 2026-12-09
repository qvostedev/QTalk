package com.qvoste.qtalk.ui.calls.model

interface PresenceStatusStore {
    fun load(): EmployeeStatus?

    fun save(status: EmployeeStatus?)
}

class InMemoryPresenceStatusStore(private var status: EmployeeStatus? = null) : PresenceStatusStore {
    override fun load(): EmployeeStatus? = status

    override fun save(status: EmployeeStatus?) {
        this.status = status
    }
}
