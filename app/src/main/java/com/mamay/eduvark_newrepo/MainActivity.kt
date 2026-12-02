package com.mamay.eduvark_newrepo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.core.datastore.SettingsStore
import com.mamay.eduvark_newrepo.core.network.EduVarkApi
import com.mamay.eduvark_newrepo.view.navigation.EduVarkApp
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var settingsStore: SettingsStore

    @Inject
    lateinit var api: EduVarkApi

    @Inject
    lateinit var sessionStore: SessionStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyDebugServerOverride()
        requestLocalNetworkPermissionIfNeeded()
        enableEdgeToEdge()
        // The redesign paints a single continuous dark canvas; the platform contrast
        // scrim behind the gesture bar would add a darker `#101010` band.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            // One DataStore read supplies role, password/VARK gates, and session
            // identity. Loading is distinct from Ended so the login screen is
            // never shown optimistically while the first read is still pending.
            val session by sessionStore.session.collectAsStateWithLifecycle(
                initialValue = SessionSnapshot.Loading,
            )
            EduVarkTheme {
                EduVarkApp(session = session)
            }
        }
    }

    private fun applyDebugServerOverride() {
        if (!BuildConfig.DEBUG) return
        val override = intent?.getStringExtra("api_base_url")?.trim()
        lifecycleScope.launch {
            if (!override.isNullOrBlank()) {
                settingsStore.saveBaseUrl(override)
            }
            runCatching { api.health() }
                .onSuccess { response ->
                    Log.i("EduVARK", "Server probe OK: " + response.data?.status)
                }
                .onFailure { error ->
                    Log.e(
                        "EduVARK",
                        "Server probe failed: " + error.javaClass.simpleName + ": " + error.message,
                    )
                }
        }
    }

    private fun requestLocalNetworkPermissionIfNeeded() {
        if (!BuildConfig.DEBUG || Build.VERSION.SDK_INT < 36) return
        val permission = Manifest.permission.ACCESS_LOCAL_NETWORK
        if (ContextCompat.checkSelfPermission(this, permission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(permission), LOCAL_NETWORK_REQUEST)
        }
    }

    private companion object {
        const val LOCAL_NETWORK_REQUEST = 1001
    }
}
