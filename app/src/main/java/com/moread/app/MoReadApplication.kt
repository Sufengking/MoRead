package com.moread.app

import android.app.Application
import com.moread.app.core.AppContainer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class MoReadApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(this)
        container = AppContainer(this)
    }

    override fun onTerminate() {
        container.ttsController.release()
        super.onTerminate()
    }
}
