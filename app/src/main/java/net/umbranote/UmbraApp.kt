package net.umbranote

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import net.umbranote.data.NoteStore
import net.umbranote.data.SettingsRepo
import net.umbranote.sync.SyncEngine
import java.io.File

class UmbraApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var store: NoteStore
    lateinit var settings: SettingsRepo
    lateinit var sync: SyncEngine

    override fun onCreate() {
        super.onCreate()
        store = NoteStore(File(filesDir, "umbra"))
        settings = SettingsRepo(this)
        sync = SyncEngine(this, store, settings, scope)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = sync.requestSync()
            override fun onStop(owner: LifecycleOwner) = sync.requestSync()
        })
    }
}
