package com.shrey.lookalike

import android.app.Application
import com.shrey.lookalike.ml.FaceEngine

class LookAlikeApp : Application() {
    val engine by lazy { FaceEngine(this) }
}
