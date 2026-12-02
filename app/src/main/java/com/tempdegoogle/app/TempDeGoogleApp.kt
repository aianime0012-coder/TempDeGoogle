package com.tempdegoogle.app

import android.app.Application
import com.tempdegoogle.app.shizuku.ShizukuPackageManager
import com.tempdegoogle.app.workprofile.WorkProfileManager

class TempDeGoogleApp : Application() {
    lateinit var shizukuManager: ShizukuPackageManager
        private set
    lateinit var workProfileManager: WorkProfileManager
        private set

    override fun onCreate() {
        super.onCreate()
        shizukuManager = ShizukuPackageManager(this).apply {
            registerListeners()
        }
        workProfileManager = WorkProfileManager(this)
    }
}
