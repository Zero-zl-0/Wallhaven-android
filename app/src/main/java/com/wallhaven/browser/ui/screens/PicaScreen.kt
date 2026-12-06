package com.wallhaven.browser.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wallhaven.browser.data.*
import com.wallhaven.browser.ui.components.*
import com.wallhaven.browser.ui.vm.LibraryViewModel
import kotlinx.coroutines.launch

@Composable
fun PicaScreen(library: LibraryViewModel, onOpen: (Wallpaper) -> Unit, onSourceChange: (String) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PicaApi.init(context) }
    var logged by remember { mutableStateOf(PicaApi.hasSession()) }
    var email by remember { mutableStateOf("") }; var password by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }; var items by remember { mutableStateOf<List<Wallpaper>>(emptyList()) }
    var page by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(logged) {
        if (logged && items.isEmpty()) {
            busy = true
            runCatching { items = PicaApi.latest(1) }.onFailure { error = it.message }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitleHeader("哔咔漫画", if (logged) "登录后搜索漫画" else "登录哔咔账号后浏览")
        Spacer(Modifier.height(12.dp)); SourceSwitch(SOURCE_PICA, onSourceChange)
        if (!logged) {
            OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), label = { Text("邮箱或用户名") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), singleLine = true)
            OutlinedTextField(password, { password = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), label = { Text("密码") }, visualTransformation = PasswordVisualTransformation())
            Button(onClick = { scope.launch { busy = true; error = null; runCatching { PicaApi.login(context, email.trim(), password); logged = true }.onFailure { error = it.message }; busy = false } }, enabled = !busy, modifier = Modifier.padding(20.dp)) { Text(if (busy) "登录中…" else "登录") }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("搜索漫画") }, singleLine = true)
                Button(onClick = { scope.launch { busy = true; error = null; page = 1; runCatching { items = if (query.isBlank()) PicaApi.latest(1) else PicaApi.searchItems(query, 1) }.onFailure { error = it.message }; busy = false } }, enabled = !busy) { Text("搜索") }
            }
            TextButton(onClick = { PicaApi.logout(context); logged = false; items = emptyList() }) { Text("退出登录") }
            if (busy) CircularProgressIndicator(Modifier.padding(20.dp))
            error?.let { Text(it, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error) }
            LazyVerticalGrid(columns = GridCells.Adaptive(145.dp), contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.uid }) { item -> WallpaperCard(wallpaper = item, isFavorite = library.favorites.any { it.uid == item.uid }, onClick = { onOpen(item) }) }
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = { scope.launch { busy = true; val next = page + 1; runCatching { val more = if (query.isBlank()) PicaApi.latest(next) else PicaApi.searchItems(query, next); items = items + more.filterNot { n -> items.any { it.id == n.id } }; page = next }.onFailure { error = it.message }; busy = false } }, enabled = !busy) { Text(if (busy) "加载中…" else "加载更多") }
                }
            }
        }
        if (!logged) error?.let { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error) }
    }
}
