package io.github.karvanidx.pocketllm

import android.app.Application

class PocketLlmApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Installed here rather than in the Activity: a crash before onCreate of the
        // Activity would otherwise be lost.
        CrashReporter.install(this)
    }
}
