package su.nepom.budget.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import su.nepom.budget.android.AppContainer
import su.nepom.budget.android.BudgetApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as BudgetApp).container
        setContent {
            MaterialTheme {
                val ready by container.ready.collectAsState()
                val needsPlace by container.needsPlace.collectAsState()
                when {
                    ready -> BudgetHome(container)
                    needsPlace -> PlaceSetupScreen(onSet = container::setPlace)
                    else -> LoadingScreen()
                }
            }
        }
    }
}

private enum class Tab(val label: String) { ACCOUNTS("Счета"), TRANSACTIONS("Проводки"), SETTINGS("Настройки") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetHome(container: AppContainer) {
    var tab by remember { mutableStateOf(Tab.ACCOUNTS) }
    var newOperation by remember { mutableStateOf(false) }

    if (newOperation) {
        NewOperationScreen(
            repository = container.repository,
            onClose = { newOperation = false },
        )
        return
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(tab.label) }) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.ACCOUNTS -> Icons.Filled.List
                                    Tab.TRANSACTIONS -> Icons.Filled.List
                                    Tab.SETTINGS -> Icons.Filled.Settings
                                },
                                contentDescription = t.label,
                            )
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab != Tab.SETTINGS) {
                FloatingActionButton(onClick = { newOperation = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "Новая операция")
                }
            }
        },
    ) { padding ->
        when (tab) {
            Tab.ACCOUNTS -> AccountsScreen(container.repository, Modifier.padding(padding))
            Tab.TRANSACTIONS -> TransactionsScreen(container.repository, Modifier.padding(padding))
            Tab.SETTINGS -> SettingsScreen(container, Modifier.padding(padding))
        }
    }
}

@Composable
private fun LoadingScreen() {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        androidx.compose.material3.CircularProgressIndicator()
    }
}

@Composable
private fun PlaceSetupScreen(onSet: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp)) {
        Text("Укажите идентификатор этого устройства (place)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("place, напр. phone") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        )
        Button(onClick = { if (text.isNotBlank()) onSet(text.trim()) }, enabled = text.isNotBlank()) {
            Text("Продолжить")
        }
    }
}
