package com.athulkrishna.anchor

import android.app.Application
import com.athulkrishna.anchor.data.AnchorRepository

class AnchorApplication : Application() {
    lateinit var repository: AnchorRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AnchorRepository(applicationContext)
    }
}
