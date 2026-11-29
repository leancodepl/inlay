package co.leancode.inlay.example.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import co.leancode.inlay.InlayFragmentHostDelegate
import co.leancode.inlay.KeyValueStorageImpl
import co.leancode.inlay.compose.InlayFlutterDialog
import co.leancode.inlay.compose.InlayFlutterScreen
import co.leancode.example_module.generated.BadgeLevel
import co.leancode.example_module.generated.ConfirmActionDialog
import co.leancode.example_module.generated.CounterPage
import co.leancode.example_module.generated.CounterStore
import co.leancode.example_module.generated.ProfilePage
import co.leancode.example_module.generated.UserBadge

class ComposeActivity : AppCompatActivity() {
  private val inlayHost by lazy { InlayFragmentHostDelegate(this) }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContent {
      MaterialTheme {
        ComposeHost()
      }
    }
  }

  override fun onPostResume() {
    super.onPostResume()
    inlayHost.onPostResume()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    inlayHost.onNewIntent(intent)
  }

  @Deprecated("Deprecated in Java")
  override fun onBackPressed() {
    if (!inlayHost.onBackPressed()) {
      @Suppress("DEPRECATION")
      super.onBackPressed()
    }
  }

  @Deprecated("Deprecated in Java")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    @Suppress("DEPRECATION")
    super.onActivityResult(requestCode, resultCode, data)
    inlayHost.onActivityResult(requestCode, resultCode, data)
  }

  override fun onRequestPermissionsResult(
    requestCode: Int,
    permissions: Array<out String>,
    grantResults: IntArray,
  ) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    inlayHost.onRequestPermissionsResult(requestCode, permissions, grantResults)
  }

  override fun onUserLeaveHint() {
    super.onUserLeaveHint()
    inlayHost.onUserLeaveHint()
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    inlayHost.onTrimMemory(level)
  }
}

@Composable
private fun ComposeHost() {
  val navController = rememberNavController()
  // Saveable, so an open dialog and its result survive a rotation.
  var lastDialogResult by rememberSaveable { mutableStateOf<String?>(null) }
  var showConfirmDialog by rememberSaveable { mutableStateOf(false) }
  NavHost(navController = navController, startDestination = "home") {
    composable("home") {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text("Compose + Flutter integration")
        Button(onClick = { navController.navigate("flutter-counter") }) {
          Text("Open Flutter Counter")
        }
        Button(onClick = { navController.navigate("flutter-profile/42") }) {
          Text("Open Flutter Profile")
        }
        Button(onClick = { navController.navigate("native-counter") }) {
          Text("Open native Compose Counter")
        }
        Button(onClick = { showConfirmDialog = true }) {
          Text("Open Confirm Dialog")
        }
        lastDialogResult?.let {
          Text("Confirm dialog returned: $it")
        }
      }
      InlayFlutterDialog(
        isPresented = showConfirmDialog,
        route = ConfirmActionDialog(action = "delete", message = "Are you sure?"),
        onDismissRequest = { showConfirmDialog = false },
        onResult = { confirmed ->
          lastDialogResult = confirmed?.toString() ?: "dismissed"
        },
      )
    }

    composable("flutter-counter") {
      InlayFlutterScreen(
        route = CounterPage(seed = null),
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding(),
      )
    }

    composable("flutter-profile/{userId}") { backStackEntry ->
      val userId = backStackEntry.arguments?.getString("userId") ?: "42"
      InlayFlutterScreen(
        route = ProfilePage(
          userId = userId,
          badges = listOf(UserBadge("Compose badge", BadgeLevel.silver)),
        ),
        modifier = Modifier
          .fillMaxSize()
          .statusBarsPadding(),
      )
    }

    composable("native-counter") {
      NativeCounterComposeScreen(
        onBack = { navController.popBackStack() },
      )
    }
  }
}

@Composable
private fun NativeCounterComposeScreen(onBack: () -> Unit) {
  val storage = remember { KeyValueStorageImpl.createScope() }
  val store = remember { CounterStore(storage) }

  var count by remember { mutableLongStateOf(store.count) }
  var updatedBy by remember { mutableStateOf(store.lastUpdatedBy) }

  DisposableEffect(Unit) {
    storage.startObserving {
      count = store.count
      updatedBy = store.lastUpdatedBy
    }
    onDispose {
      storage.dispose()
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .statusBarsPadding()
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Button(onClick = onBack) {
      Text("Back")
    }
    Text("Native Compose Counter")
    Text("Count: $count")
    Text("Last updated by: $updatedBy")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = {
        store.count = store.count + 1
        store.lastUpdatedBy = "android-compose"
        count = store.count
        updatedBy = store.lastUpdatedBy
      }) {
        Text("+")
      }
      Button(onClick = {
        store.count = store.count - 1
        store.lastUpdatedBy = "android-compose"
        count = store.count
        updatedBy = store.lastUpdatedBy
      }) {
        Text("-")
      }
    }
  }
}
