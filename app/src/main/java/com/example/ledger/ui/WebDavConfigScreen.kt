package com.example.ledger.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.WebDavConfig
import kotlinx.coroutines.launch

/** WebDAV 连接配置独立页：从云同步页点击跳转进来，填好后保存并返回。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebDavConfigScreen(vm: AppViewModel, nav: NavHostController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cfg by vm.webDavConfig.collectAsState()

    var cfgUrl by remember { mutableStateOf(cfg.url) }
    var cfgUser by remember { mutableStateOf(cfg.username) }
    var cfgPass by remember { mutableStateOf(cfg.password) }
    var busy by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("连接配置") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "配置一次即可，账单和记物的云同步共用此连接。信息只保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outline
            )
            WhiteCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("坚果云 WebDAV", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "服务器填 https://dav.jianguoyun.com/dav/，账号为注册邮箱，密码用网页版「账户信息 → 安全选项」生成的第三方应用密码（不是登录密码）。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    OutlinedTextField(
                        value = cfgUrl, onValueChange = { cfgUrl = it },
                        label = { Text("服务器地址") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cfgUser, onValueChange = { cfgUser = it },
                        label = { Text("账号（邮箱）") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cfgPass, onValueChange = { cfgPass = it },
                        label = { Text("应用密码") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (busy) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                }
            }
            resultText?.let {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(it, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }

            fun currentConfig() = WebDavConfig(cfgUrl.trim(), cfgUser.trim(), cfgPass)

            Button(
                onClick = {
                    val c = currentConfig()
                    if (c.url.isEmpty() || c.username.isEmpty() || c.password.isEmpty()) {
                        resultText = "❌ 请填全服务器地址、账号和应用密码"
                    } else {
                        vm.saveWebDavConfig(c)
                        Toast.makeText(context, "✅ 云端配置已保存", Toast.LENGTH_SHORT).show()
                        nav.popBackStack()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.CloudSync, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("保存配置并返回")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        busy = true
                        resultText = null
                        val r = vm.testWebDav(currentConfig())
                        busy = false
                        resultText = r.fold(
                            onSuccess = { "✅ 连接成功，云端配置可用" },
                            onFailure = { "❌ ${it.message ?: "连接失败"}" }
                        )
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("测试连接") }
        }
    }
}
