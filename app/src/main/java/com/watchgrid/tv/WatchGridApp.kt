package com.watchgrid.tv

import android.app.Application
import com.watchgrid.tv.data.AppRepository

class WatchGridApp : Application() {
    lateinit var repository: AppRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
    }
}
