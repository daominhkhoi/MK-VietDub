package com.mk.vietdub

import android.app.Application
import org.junit.Test

class MkAppTest {
    @Test
    fun manifestApplicationCanBeLoaded() {
        Class.forName("com.mk.vietdub.MkApp", false, javaClass.classLoader)
            .asSubclass(Application::class.java)
            .getConstructor()
    }
}
