package io.github.romanvht.byedpi.services

import android.app.Service
import android.content.Intent
import android.os.IBinder

open class ByeDpiTestProxyService : Service() {
    private val session by lazy { NativeSession(this) }

    override fun onBind(intent: Intent): IBinder? {
        return if (intent.action == EngineProtocol.BOUND_CONTROL_ACTION && session.onBound()) {
            session.binder
        } else {
            null
        }
    }

    override fun onUnbind(intent: Intent): Boolean {
        session.onUnbound()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        session.destroy()
        super.onDestroy()
    }
}

class ByeDpiBenchmarkProxyService : ByeDpiTestProxyService()
