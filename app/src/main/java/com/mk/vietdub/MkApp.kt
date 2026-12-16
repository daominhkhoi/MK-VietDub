package com.mk.vietdub

import android.app.Application

class MkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.init(this)
    }
}
