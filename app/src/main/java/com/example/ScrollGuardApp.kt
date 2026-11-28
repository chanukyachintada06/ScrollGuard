package com.example

import android.app.Application
import com.example.data.db.ScrollGuardDatabase
import com.example.data.repository.ScrollGuardRepository
import com.example.security.EncryptedBackupManager
import com.example.security.SecurityVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScrollGuardApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val securityVault: SecurityVault by lazy {
        SecurityVault(this)
    }

    val database: ScrollGuardDatabase by lazy {
        ScrollGuardDatabase.getInstance(this, securityVault)
    }

    val repository: ScrollGuardRepository by lazy {
        ScrollGuardRepository(database)
    }

    val backupManager: EncryptedBackupManager by lazy {
        EncryptedBackupManager(this)
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            repository.seedDefaultRulesIfEmpty()
        }
    }
}
