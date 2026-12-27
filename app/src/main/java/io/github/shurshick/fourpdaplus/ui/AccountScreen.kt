package io.github.shurshick.fourpdaplus.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.shurshick.fourpdaplus.data.AuthFailure
import io.github.shurshick.fourpdaplus.data.AuthProblem
import io.github.shurshick.fourpdaplus.data.ForumAuth
import io.github.shurshick.fourpdaplus.data.LoginChallenge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class AccountScreenState(
    val loading: Boolean = true,
    val bitmap: Bitmap? = null,
    val canRemember: Boolean = false,
    val error: AuthFailure? = null,
    val signedOutLocally: Boolean = false,
)

internal class AccountModel(private val auth: ForumAuth) : ViewModel() {
    private val mutableState = MutableStateFlow(AccountScreenState())
    val state = mutableState.asStateFlow()
    val account = auth.account
    private var challenge: LoginChallenge? = null

    init {
        viewModelScope.launch {
            auth.restore()
            if (account.value == null) loadCaptcha() else mutableState.value = AccountScreenState(loading = false)
        }
    }

    fun refresh() {
        if (mutableState.value.loading) return
        mutableState.value = AccountScreenState()
        viewModelScope.launch { loadCaptcha() }
    }

    fun signIn(login: String, password: String, digits: String, remember: Boolean) {
        val form = challenge ?: return
        if (mutableState.value.loading || login.isBlank() || password.isEmpty() || digits.isBlank()) return
        challenge = null
        mutableState.value = AccountScreenState()
        viewModelScope.launch {
            try {
                auth.signIn(form, login, password, digits, remember)
                mutableState.value = AccountScreenState(loading = false)
            } catch (e: AuthFailure) {
                mutableState.value = AccountScreenState(loading = false, error = e)
            }
        }
    }

    fun signOut() {
        if (mutableState.value.loading) return
        mutableState.value = AccountScreenState()
        viewModelScope.launch {
            try {
                val confirmed = auth.signOut()
                mutableState.value = AccountScreenState(loading = false, signedOutLocally = !confirmed)
            } catch (e: AuthFailure) {
                mutableState.value = AccountScreenState(loading = false, error = e)
            }
        }
    }

    private suspend fun loadCaptcha() {
        challenge = null
        try {
            val form = auth.challenge()
            val bitmap = withContext(Dispatchers.Default) { decodeCaptcha(form.image) }
                ?: throw AuthFailure(AuthProblem.Captcha)
            challenge = form
            mutableState.value = AccountScreenState(loading = false, bitmap = bitmap, canRemember = form.form.rememberValue != null)
        } catch (e: AuthFailure) {
            mutableState.value = AccountScreenState(loading = false, error = e)
        }
    }

    private fun decodeCaptcha(bytes: ByteArray): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth !in 1..1024 || options.outHeight !in 1..1024) return null
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}

@Composable
internal fun AccountScreen(model: AccountModel, openProfile: (String) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val account by model.account.collectAsStateWithLifecycle()
    var login by remember { mutableStateOf("") }
    val password = remember { TextFieldState() }
    var digits by remember(state.bitmap) { mutableStateOf("") }
    var rememberSession by remember { mutableStateOf(true) }
    LazyColumn(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {

        if (state.loading) item {
            LinearProgressIndicator(Modifier.fillMaxWidth())

        }
        state.error?.let { error ->
            item {
                Text(errorText(error), Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
            }
        }
        val active = account
        if (active != null) item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Initial(active.name)
                    Text(active.name, style = MaterialTheme.typography.titleLarge)
                }
                Text(if (active.persisted) "Сессия сохранена на устройстве" else "Вход действует до закрытия приложения",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, onClick = { openProfile(active.id) }) { Text("Мой профиль") }
                TextButton(onClick = model::signOut, enabled = !state.loading) { Text("Выйти", color = MaterialTheme.colorScheme.error) }
            }
        } else if (!state.loading && state.bitmap == null) item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                if (state.signedOutLocally) Text("Сессия удалена с устройства. 4PDA не подтвердил выход.")
                Button(onClick = model::refresh) { Text("Загрузить капчу") }
            }
        } else if (state.bitmap != null) item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(login, { login = it.take(255) }, Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Логин") }, singleLine = true)
                OutlinedSecureTextField(
                    state = password,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Пароль") },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                )
                state.bitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Капча 4PDA",
                        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth()
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height),
                    )
                }
                TextButton(onClick = model::refresh) { Text("Обновить капчу") }
                OutlinedTextField(digits, { digits = it.filter { digit -> digit in '0'..'9' }.take(4) }, Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium, colors = formColors(), label = { Text("Число с картинки") }, singleLine = true,
                    supportingText = { Text("Введи написанное число цифрами") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (state.canRemember) {
                    Row(Modifier.fillMaxWidth().toggleable(value = rememberSession, onValueChange = { rememberSession = it }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(rememberSession, onCheckedChange = null, Modifier.padding(end = 12.dp, top = 12.dp, bottom = 12.dp))
                        Text("Запомнить вход")
                    }
                }
                Button(
                    modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    enabled = !state.loading && login.isNotBlank() && password.text.isNotEmpty() && digits.isNotEmpty(),
                    onClick = {
                        model.signIn(login, password.text.toString(), digits, state.canRemember && rememberSession)
                        password.clearText()
                        digits = ""
                    },
                ) { Text("Войти") }
            }
        }
    }
}

private fun errorText(error: AuthFailure): String {
    val message = when (error.problem) {
        AuthProblem.Challenge -> "4PDA запрашивает проверку браузера"
        AuthProblem.Dns -> "Не удалось определить адрес 4PDA"
        AuthProblem.Timeout -> "4PDA не ответил вовремя"
        AuthProblem.Connection -> "Нет соединения с 4PDA"
        AuthProblem.Tls -> "Ошибка защищённого соединения"
        AuthProblem.Page -> "4PDA вернул неожиданную страницу входа"
        AuthProblem.Captcha -> "Проверка капчи не прошла. Загрузите новую картинку"
        AuthProblem.Denied -> "4PDA не подтвердил вход. Проверьте логин, пароль и капчу"
        AuthProblem.Storage -> "Не удалось удалить сохранённую сессию"
    }
    return error.status?.let { "$message · HTTP $it" } ?: message
}
