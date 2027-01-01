package com.mamay.eduvark_newrepo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mamay.eduvark_newrepo.core.datastore.SessionSnapshot
import com.mamay.eduvark_newrepo.core.datastore.SessionStore
import com.mamay.eduvark_newrepo.view.navigation.EduVarkApp
import com.mamay.eduvark_newrepo.ui.theme.EduVarkTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionStore: SessionStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
}
