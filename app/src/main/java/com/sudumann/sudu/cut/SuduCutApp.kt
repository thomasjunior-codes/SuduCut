package com.sudumann.sudu.cut

import android.app.Application
import com.sudumann.sudu.cut.di.AppContainer

class SuduCutApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
