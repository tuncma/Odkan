package com.odkan.android.agent

import android.app.Application
import com.odkan.android.agent.engine.UniversalAgentOrchestrator

class OdkanApplication : Application() {

    lateinit var orchestrator: UniversalAgentOrchestrator
        private set

    override fun onCreate() {
        super.onCreate()
        orchestrator = UniversalAgentOrchestrator(this)
    }
}
