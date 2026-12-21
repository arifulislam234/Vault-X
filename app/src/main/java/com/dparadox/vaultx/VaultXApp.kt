package com.dparadox.vaultx

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.dparadox.vaultx.data.Settings
import com.dparadox.vaultx.data.db.AppDatabase
import com.dparadox.vaultx.data.db.MIGRATION_1_2
import com.dparadox.vaultx.data.db.MIGRATION_2_3
import com.dparadox.vaultx.data.db.MIGRATION_3_4
import com.dparadox.vaultx.data.db.MIGRATION_4_5
import com.dparadox.vaultx.data.db.MIGRATION_5_6
import com.dparadox.vaultx.data.db.MIGRATION_6_7
import com.dparadox.vaultx.data.files.TrashRepo
import com.dparadox.vaultx.media.MusicPlayer
import com.dparadox.vaultx.share.ShareManager
import com.dparadox.vaultx.work.Notif
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Tiny manual DI container (no Hilt/KSP surprises). */
class ServiceLocator(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db: AppDatabase = Room.databaseBuilder(app, AppDatabase::class.java, "vaultx.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
        .fallbackToDestructiveMigration().build()
    val settings = Settings(app)
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.MINUTES)
        .readTimeout(15, TimeUnit.MINUTES)
        .build()
    val drive = com.dparadox.vaultx.data.drive.DriveClient(http, settings)
    val trash = TrashRepo(db.trashDao(), settings)
    val share = ShareManager(app, db, scope, settings)
    val music = MusicPlayer(app)
    val queue = com.dparadox.vaultx.data.files.OperationQueue(scope, db.opLogDao())
}

class VaultXApp : Application(), ImageLoaderFactory {
    lateinit var sl: ServiceLocator

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        sl = ServiceLocator(this)
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(Notif.CH_TRANSFER, "Transfers", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(Notif.CH_SHARE, "Sharing", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(Notif.CH_PLAYBACK, "Music playback", NotificationManager.IMPORTANCE_LOW))
        }
        sl.scope.launch(Dispatchers.IO) {
            runCatching { sl.trash.autoClean() }
            runCatching { sl.db.shareDao().deactivateAll() }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}
