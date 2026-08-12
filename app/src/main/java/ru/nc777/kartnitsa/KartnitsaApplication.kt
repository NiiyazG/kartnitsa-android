package ru.nc777.kartnitsa

import android.app.Application
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.nc777.kartnitsa.backup.BackupService
import ru.nc777.kartnitsa.data.*

class KartnitsaApplication : Application() {
    val database by lazy { Room.databaseBuilder(this, CardDatabase::class.java, "kartnitsa.db").build() }
    val photoAccessManager by lazy { PhotoAccessManager(this) }
    val repository by lazy {
        CardRepository(database.cardDao()) { cards, retained -> photoAccessManager.reconcile(cards, retained) }
    }
    val backupService by lazy { BackupService(contentResolver, repository) }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            delay(2_000L)
            while (true) {
                repository.reconcilePhotoAccess()
                delay(PhotoAccessManager.RECONCILIATION_INTERVAL_MS)
            }
        }
    }
}
