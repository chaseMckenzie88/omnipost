package com.omnipost.app

import android.app.Application
import com.omnipost.app.data.OmnipostRepository

class OmnipostApp : Application() {

    /**
     * Single repository instance for the process. Small enough not to warrant a
     * DI framework yet; if the graph grows past a few objects, move to Hilt.
     */
    val repository: OmnipostRepository by lazy { OmnipostRepository() }
}
