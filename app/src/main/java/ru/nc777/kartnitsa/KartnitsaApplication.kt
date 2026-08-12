package ru.nc777.kartnitsa

import android.app.Application
import androidx.room.Room
import ru.nc777.kartnitsa.backup.BackupService
import ru.nc777.kartnitsa.data.*

class KartnitsaApplication : Application() {
    val database by lazy { Room.databaseBuilder(this, CardDatabase::class.java, "kartnitsa.db").build() }
    val repository by lazy { CardRepository(database.cardDao()) }
    val backupService by lazy { BackupService(contentResolver, repository) }
}
