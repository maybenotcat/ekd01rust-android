package com.maybenotcat.ekd01

import android.os.Bundle
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.maybenotcat.ekd01.ui.theme.EKD01Theme

class MainActivity : ComponentActivity() {
  private var restore: Job? = null

  override fun onResume() {
    super.onResume()
    restore = lifecycleScope.launch {
      val allowed = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
      if (allowed && (application as Ekd01Application).profiles.profiles.first().any { it.reconnect }) {
        ContextCompat.startForegroundService(this@MainActivity, Intent(this@MainActivity, ConnectionService::class.java))
      }
    }
  }

  override fun onPause() {
    restore?.cancel()
    super.onPause()
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge()
    setContent {
      EKD01Theme { Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { MainNavigation() } }
    }
  }
}
