package com.stilted.secretaryllm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stilted.secretaryllm.network.*
import com.stilted.secretaryllm.ui.theme.SecretaryLLMTheme
import com.stilted.secretaryllm.BuildConfig
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.os.Handler
import android.os.Looper
import android.media.MediaPlayer
import android.media.AudioManager
import java.io.File
import java.io.FileOutputStream
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.TimeZone
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.TextButton

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionManager.init(this)
        setContent { 
            SecretaryLLMTheme {
                AppRoot() 
            }
        }
    }
}

enum class Screen { Calendar, Add, Assistant }

@Composable
fun AppRoot() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        val snackbarHostState = remember { SnackbarHostState() }
        val tokens by SessionManager.tokensFlow.collectAsState(initial = Tokens())
        if (tokens.access.isBlank()) {
            AuthScreen(snackbarHostState)
        } else {
            SecretaryApp()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecretaryApp() {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(Screen.Calendar) }
    var showDebugDialog by remember { mutableStateOf(false) }
    var debugInfo by remember { mutableStateOf("") }
    var debugLoading by remember { mutableStateOf(false) }
    
    val titles = mapOf(
        Screen.Calendar to "Calendario",
        Screen.Add to "Agregar",
        Screen.Assistant to "Asistente"
    )

    // Debug Dialog
    if (showDebugDialog) {
        AlertDialog(
            onDismissRequest = { showDebugDialog = false },
            confirmButton = {
                TextButton(onClick = { showDebugDialog = false }) {
                    Text("Cerrar")
                }
            },
            title = { Text("Debug Info") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (debugLoading) {
                        CircularProgressIndicator()
                    } else {
                        Text(debugInfo, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(titles[current] ?: "Secretary LLM") },
                actions = {
                    // Debug button
                    TextButton(onClick = {
                        scope.launch {
                            debugLoading = true
                            showDebugDialog = true
                            val token = SessionManager.accessToken()
                            val sb = StringBuilder()
                            sb.appendLine("=== LOCAL TOKEN INFO ===")
                            sb.appendLine("Token length: ${token.length}")
                            sb.appendLine("Token empty: ${token.isBlank()}")
                            if (token.isNotBlank()) {
                                sb.appendLine("Token preview: ${token.take(50)}...")
                            }
                            sb.appendLine()
                            
                            // Test debug-headers endpoint
                            sb.appendLine("=== DEBUG HEADERS (what server sees) ===")
                            sb.appendLine("(Check Logcat for TokenInterceptor logs)")
                            try {
                                val headers = ApiClient.auth.debugHeaders()
                                sb.appendLine("Server time: ${headers.serverTimeUtc}")
                                sb.appendLine("Has Auth header: ${headers.hasAuthHeader}")
                                sb.appendLine("Auth header length: ${headers.authHeaderLength}")
                                sb.appendLine("Auth preview: ${headers.authHeaderPreview}")
                                sb.appendLine("Has X-Auth-Token: ${headers.hasCustomAuthHeader}")
                                sb.appendLine("X-Auth-Token length: ${headers.customAuthHeaderLength}")
                                sb.appendLine("Total headers: ${headers.totalHeaderCount}")
                                sb.appendLine("Header names: ${headers.allHeaderNames?.joinToString()}")
                            } catch (e: Exception) {
                                sb.appendLine("Error calling debug-headers: ${e.message}")
                            }
                            sb.appendLine()
                            
                            // Test validate-token endpoint
                            if (token.isNotBlank()) {
                                try {
                                    sb.appendLine("=== TOKEN VALIDATION ===")
                                    val validation = ApiClient.auth.validateToken(ValidateTokenRequest(token))
                                    sb.appendLine("Valid: ${validation.valid}")
                                    sb.appendLine("Error: ${validation.error ?: "none"}")
                                    validation.tokenInfo?.let { info ->
                                        sb.appendLine("Issuer: ${info.issuer} (expected: ${info.expectedIssuer}, match: ${info.issuerMatch})")
                                        sb.appendLine("Audience: ${info.audience} (expected: ${info.expectedAudience}, match: ${info.audienceMatch})")
                                        sb.appendLine("Valid from: ${info.validFrom}")
                                        sb.appendLine("Valid to: ${info.validTo}")
                                        sb.appendLine("Server time: ${info.serverTimeUtc}")
                                        sb.appendLine("Expired: ${info.isExpired}")
                                        sb.appendLine("Not yet valid: ${info.isNotYetValid}")
                                    }
                                } catch (e: Exception) {
                                    sb.appendLine("Error validating token: ${e.message}")
                                }
                            }
                            
                            // Test protected endpoint /api/Auth/me
                            sb.appendLine()
                            sb.appendLine("=== TEST PROTECTED ENDPOINT (/api/Auth/me) ===")
                            try {
                                val me = ApiClient.auth.me()
                                sb.appendLine("SUCCESS! User: ${me.email} (ID: ${me.id})")
                            } catch (e: retrofit2.HttpException) {
                                sb.appendLine("FAILED with HTTP ${e.code()}: ${e.message()}")
                                sb.appendLine("This means the Authorization header is NOT being sent or accepted")
                            } catch (e: Exception) {
                                sb.appendLine("Error: ${e.javaClass.simpleName}: ${e.message}")
                            }
                            
                            debugInfo = sb.toString()
                            debugLoading = false
                        }
                    }) { Text("Debug") }
                    
                    TextButton(onClick = {
                        scope.launch {
                            SessionManager.clear()
                            snackbarHostState.showSnackbar("Sesión cerrada")
                        }
                    }) { Text("Salir") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = current == Screen.Calendar,
                    onClick = { current = Screen.Calendar },
                    label = { Text("Calendario") },
                    icon = { }
                )
                NavigationBarItem(
                    selected = current == Screen.Add,
                    onClick = { current = Screen.Add },
                    label = { Text("Agregar") },
                    icon = { }
                )
                NavigationBarItem(
                    selected = current == Screen.Assistant,
                    onClick = { current = Screen.Assistant },
                    label = { Text("Asistente") },
                    icon = { }
                )
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (current) {
                Screen.Calendar -> CalendarScreen(snackbarHostState)
                Screen.Add -> AddEventScreen(snackbarHostState)
                Screen.Assistant -> AssistantScreen(snackbarHostState)
            }
        }
    }
}

@Composable
fun AuthScreen(snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    
    // Dialog states
    var showLoadingDialog by remember { mutableStateOf(false) }
    var showErrorDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var showSuccessDialog by remember { mutableStateOf(false) }
    var successMessage by remember { mutableStateOf("") }

    // Loading Dialog
    if (showLoadingDialog) {
        AlertDialog(
            onDismissRequest = { /* No dismiss while loading */ },
            confirmButton = {},
            title = { Text("Procesando...") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(if (isRegister) "Creando cuenta..." else "Iniciando sesión...")
                }
            }
        )
    }

    // Error Dialog
    if (showErrorDialog) {
        AlertDialog(
            onDismissRequest = { showErrorDialog = false },
            confirmButton = {
                TextButton(onClick = { showErrorDialog = false }) {
                    Text("Aceptar")
                }
            },
            title = { Text("Error", color = MaterialTheme.colorScheme.error) },
            text = {
                Column {
                    Text(errorMessage)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Verifica tu conexión y que el servidor esté activo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    // Success Dialog
    if (showSuccessDialog) {
        AlertDialog(
            onDismissRequest = { showSuccessDialog = false },
            confirmButton = {
                TextButton(onClick = { showSuccessDialog = false }) {
                    Text("Continuar")
                }
            },
            title = { Text("¡Éxito!", color = MaterialTheme.colorScheme.primary) },
            text = { Text(successMessage) }
        )
    }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(if (isRegister) "Crear cuenta" else "Iniciar sesión", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        if (isRegister) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nombre (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            enabled = !busy && email.isNotBlank() && password.isNotBlank(),
            onClick = {
                scope.launch {
                    try {
                        busy = true
                        showLoadingDialog = true
                        if (isRegister) {
                            val resp = ApiClient.auth.register(RegisterRequest(email.trim(), password, name.ifBlank { null }))
                            showLoadingDialog = false
                            SessionManager.saveTokens(resp.accessToken, resp.refreshToken)
                            successMessage = "¡Bienvenido ${resp.user.email}!\nTu cuenta ha sido creada exitosamente."
                            showSuccessDialog = true
                        } else {
                            val resp = ApiClient.auth.login(LoginRequest(email.trim(), password))
                            showLoadingDialog = false
                            SessionManager.saveTokens(resp.accessToken, resp.refreshToken)
                            successMessage = "¡Hola ${resp.user.email}!\nSesión iniciada correctamente."
                            showSuccessDialog = true
                        }
                    } catch (e: retrofit2.HttpException) {
                        showLoadingDialog = false
                        val errorBody = e.response()?.errorBody()?.string() ?: ""
                        errorMessage = "Error HTTP ${e.code()}: ${e.message()}\n\nDetalles: $errorBody"
                        showErrorDialog = true
                    } catch (e: java.net.ConnectException) {
                        showLoadingDialog = false
                        errorMessage = "No se pudo conectar al servidor.\n\nVerifica que el backend esté ejecutándose y que la URL sea correcta."
                        showErrorDialog = true
                    } catch (e: java.net.SocketTimeoutException) {
                        showLoadingDialog = false
                        errorMessage = "Tiempo de espera agotado.\n\nEl servidor tardó demasiado en responder."
                        showErrorDialog = true
                    } catch (e: Exception) {
                        showLoadingDialog = false
                        errorMessage = "${e.javaClass.simpleName}: ${e.message ?: "Error desconocido"}"
                        showErrorDialog = true
                    } finally { 
                        busy = false 
                        showLoadingDialog = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (isRegister) "Registrarse" else "Entrar") }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { isRegister = !isRegister }) {
            Text(if (isRegister) "¿Ya tienes cuenta? Inicia sesión" else "¿No tienes cuenta? Regístrate")
        }
    }
}

enum class CalendarView { Day, Week, Month }

@Composable
fun CalendarScreen(snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var viewMode by remember { mutableStateOf(CalendarView.Day) }
    var events by remember { mutableStateOf<List<EventDto>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Calculate date range based on view mode
    val (fromDate, toDate) = remember(selectedDate, viewMode) {
        when (viewMode) {
            CalendarView.Day -> selectedDate to selectedDate
            CalendarView.Week -> {
                val startOfWeek = selectedDate.minusDays(selectedDate.dayOfWeek.value.toLong() - 1)
                startOfWeek to startOfWeek.plusDays(6)
            }
            CalendarView.Month -> {
                val startOfMonth = selectedDate.withDayOfMonth(1)
                startOfMonth to startOfMonth.plusMonths(1).minusDays(1)
            }
        }
    }

    // Load events based on date range
    LaunchedEffect(fromDate, toDate) {
        loading = true
        error = null
        try {
            events = if (fromDate == toDate) {
                ApiClient.service.getEventsByDate(fromDate.toString())
            } else {
                ApiClient.service.getEventsInRange(fromDate.toString(), toDate.plusDays(1).toString())
            }
        } catch (e: retrofit2.HttpException) {
            error = "HTTP ${e.code()}: ${e.message()}"
        } catch (e: java.net.ConnectException) {
            error = "No se pudo conectar al servidor"
        } catch (e: Exception) {
            error = "${e.javaClass.simpleName}: ${e.message}"
        } finally { loading = false }
    }

    Column(Modifier.fillMaxSize()) {
        // View mode selector
        Surface(tonalElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CalendarView.values().forEach { mode ->
                    FilterChip(
                        selected = viewMode == mode,
                        onClick = { viewMode = mode },
                        label = { 
                            Text(when (mode) {
                                CalendarView.Day -> "Día"
                                CalendarView.Week -> "Semana"
                                CalendarView.Month -> "Mes"
                            })
                        }
                    )
                }
            }
        }

        // Navigation header
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                selectedDate = when (viewMode) {
                    CalendarView.Day -> selectedDate.minusDays(1)
                    CalendarView.Week -> selectedDate.minusWeeks(1)
                    CalendarView.Month -> selectedDate.minusMonths(1)
                }
            }) { Text("◀", fontSize = 20.sp) }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    when (viewMode) {
                        CalendarView.Day -> selectedDate.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d", Locale("es")))
                        CalendarView.Week -> "${fromDate.dayOfMonth}-${toDate.dayOfMonth} ${fromDate.month.name.take(3).lowercase()}"
                        CalendarView.Month -> selectedDate.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale("es")))
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                if (viewMode == CalendarView.Day && selectedDate == LocalDate.now()) {
                    Text("Hoy", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            IconButton(onClick = {
                selectedDate = when (viewMode) {
                    CalendarView.Day -> selectedDate.plusDays(1)
                    CalendarView.Week -> selectedDate.plusWeeks(1)
                    CalendarView.Month -> selectedDate.plusMonths(1)
                }
            }) { Text("▶", fontSize = 20.sp) }
        }

        // Today button
        if (selectedDate != LocalDate.now()) {
            TextButton(
                onClick = { selectedDate = LocalDate.now() },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) { Text("Ir a hoy") }
        }

        // Day selector for Day view
        if (viewMode == CalendarView.Day) {
            DaysRow(selected = selectedDate, onSelect = { selectedDate = it })
            Spacer(Modifier.height(8.dp))
        }

        // Week grid for Week view
        if (viewMode == CalendarView.Week) {
            WeekDaysHeader(fromDate, selectedDate) { selectedDate = it }
            Spacer(Modifier.height(8.dp))
        }

        // Month grid for Month view
        if (viewMode == CalendarView.Month) {
            MonthGrid(selectedDate, events) { selectedDate = it; viewMode = CalendarView.Day }
        }

        // Loading indicator
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }

        // Error display
        error?.let {
            ElevatedCard(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }

        // Events list
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            if (events.isEmpty() && !loading && error == null) {
                Spacer(Modifier.height(32.dp))
                Text(
                    when (viewMode) {
                        CalendarView.Day -> "Sin eventos para este día"
                        CalendarView.Week -> "Sin eventos esta semana"
                        CalendarView.Month -> "Sin eventos este mes"
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // Group events by date for week/month view
                val groupedEvents = if (viewMode == CalendarView.Day) {
                    mapOf(selectedDate to events)
                } else {
                    events.groupBy { LocalDate.parse(it.start.substringBefore('T')) }
                        .toSortedMap()
                }

                groupedEvents.forEach { (date, dayEvents) ->
                    if (viewMode != CalendarView.Day) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE d", Locale("es"))),
                            fontWeight = FontWeight.SemiBold,
                            color = if (date == LocalDate.now()) MaterialTheme.colorScheme.primary 
                                   else MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    dayEvents.forEach { e ->
                        EventCard(e)
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun WeekDaysHeader(startOfWeek: LocalDate, selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        for (i in 0..6) {
            val day = startOfWeek.plusDays(i.toLong())
            val isSelected = day == selected
            val isToday = day == LocalDate.now()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(2.dp)
                    .background(
                        when {
                            isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            isToday -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.1f)
                            else -> Color.Transparent
                        },
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelect(day) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(day.dayOfWeek.name.take(1), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    day.dayOfMonth.toString(),
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun MonthGrid(currentMonth: LocalDate, events: List<EventDto>, onDayClick: (LocalDate) -> Unit) {
    val firstOfMonth = currentMonth.withDayOfMonth(1)
    val daysInMonth = currentMonth.lengthOfMonth()
    val startDayOfWeek = firstOfMonth.dayOfWeek.value // 1=Monday, 7=Sunday
    
    // Events by day for showing indicators
    val eventDays = events.map { LocalDate.parse(it.start.substringBefore('T')) }.toSet()

    Column(Modifier.padding(horizontal = 8.dp)) {
        // Day names header
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("L", "M", "X", "J", "V", "S", "D").forEach {
                Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(4.dp))

        // Calendar grid
        var dayCounter = 1
        for (week in 0..5) {
            if (dayCounter > daysInMonth) break
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (dayOfWeek in 1..7) {
                    val cellDay = week * 7 + dayOfWeek - startDayOfWeek + 1
                    if (cellDay in 1..daysInMonth) {
                        val date = firstOfMonth.plusDays((cellDay - 1).toLong())
                        val isToday = date == LocalDate.now()
                        val hasEvents = date in eventDays
                        
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .padding(2.dp)
                                .background(
                                    if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onDayClick(date) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                cellDay.toString(),
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                            if (hasEvents) {
                                Spacer(Modifier.height(2.dp))
                                Box(
                                    Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp))
                                )
                            }
                        }
                        dayCounter++
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
fun DaysRow(selected: LocalDate, onSelect: (LocalDate) -> Unit) {
    val scroll = rememberScrollState()
    val today = LocalDate.now()
    Row(Modifier.horizontalScroll(scroll)) {
        for (i in 0..13) {
            val day = today.plusDays(i.toLong())
            val isSelected = day == selected
            Column(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(width = 72.dp, height = 72.dp)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelect(day) },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(day.dayOfWeek.name.take(3), fontSize = 12.sp)
                Text(day.dayOfMonth.toString(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(day.month.name.take(3), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun EventCard(e: EventDto) {
    val start = e.start.replace('T', ' ')
    val end = e.end.replace('T', ' ')
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text(e.title, fontWeight = FontWeight.Bold)
            Text("$start - $end", fontSize = 12.sp)
            e.description?.takeIf { it.isNotBlank() }?.let { Text(it) }
            e.location?.takeIf { it.isNotBlank() }?.let { Text("Lugar: $it", fontSize = 12.sp) }
        }
    }
}

@Composable
fun AddEventScreen(snackbar: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf("09:00") }
    var durationMin by remember { mutableStateOf("60") }
    var location by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(title, onValueChange = { title = it }, label = { Text("Título") }, singleLine = true)
        OutlinedTextField(desc, onValueChange = { desc = it }, label = { Text("Descripción") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, onValueChange = { date = it }, label = { Text("Fecha (YYYY-MM-DD)") }, modifier = Modifier.weight(1f))
            OutlinedTextField(time, onValueChange = { time = it }, label = { Text("Hora (HH:mm)") }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(durationMin, onValueChange = { durationMin = it }, label = { Text("Duración min") }, modifier = Modifier.weight(1f))
            OutlinedTextField(location, onValueChange = { location = it }, label = { Text("Lugar") }, modifier = Modifier.weight(1f))
        }
        Button(enabled = !busy, onClick = {
            scope.launch {
                try {
                    busy = true
                    val start = LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)).format(fmt)
                    val end = LocalDateTime.parse(start, fmt).plusMinutes(durationMin.toLongOrNull() ?: 60).format(fmt)
                    val created = ApiClient.service.createEvent(
                        EventCreateDto(
                            title = title,
                            description = desc.ifBlank { null },
                            start = start,
                            end = end,
                            location = location.ifBlank { null }
                        )
                    )
                    snackbar.showSnackbar("Evento creado: ${created.title}")
                    title = ""; desc = ""; location = ""
                } catch (e: HttpException) {
                    snackbar.showSnackbar("HTTP ${e.code()}: ${e.message()}")
                } catch (e: Exception) {
                    snackbar.showSnackbar(e.message ?: "Error")
                } finally { busy = false }
            }
        }) { Text("Crear") }
    }
}

@Composable
fun AssistantScreen(snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    // Session-based conversation state
    var sessionId by remember { mutableStateOf<String?>(null) }
    val chat = remember { mutableStateListOf<Pair<String, String>>() }
    var sessionDraft by remember { mutableStateOf<DraftEvent?>(null) }
    var sessionConflicts by remember { mutableStateOf<List<EventDto>>(emptyList()) }

    // Voice conversation mode
    var voiceModeActive by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var isSpeaking by remember { mutableStateOf(false) }
    var partialText by remember { mutableStateOf("") }
    
    val recordAudioPermission = Manifest.permission.RECORD_AUDIO
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }

    // Function to start listening
    fun startListening() {
        if (!voiceModeActive || isSpeaking || busy) return
        if (ContextCompat.checkSelfPermission(context, recordAudioPermission) != PackageManager.PERMISSION_GRANTED) return
        
        speechRecognizer?.cancel()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale("es", "ES"))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        isListening = true
        partialText = ""
        speechRecognizer?.startListening(intent)
    }

    // Function to play TTS and restart listening after
    fun speakAndContinue(text: String, onComplete: () -> Unit) {
        if (text.isBlank()) {
            onComplete()
            return
        }
        isSpeaking = true
        scope.launch {
            try {
                val res = ApiClient.service.ttsSpeak(SpeakRequest(text))
                if (res.isSuccessful && res.body() != null) {
                    val stream = res.body()!!.byteStream()
                    val file = File(context.cacheDir, "speech.mp3")
                    FileOutputStream(file).use { output -> stream.copyTo(output) }
                    mediaPlayer?.release()
                    mediaPlayer = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        prepare()
                        setOnCompletionListener {
                            isSpeaking = false
                            onComplete()
                        }
                        start()
                    }
                } else {
                    isSpeaking = false
                    onComplete()
                }
            } catch (_: Exception) {
                isSpeaking = false
                onComplete()
            }
        }
    }

    // Send message and handle response with voice
    fun sendMessageVoice(userMsg: String) {
        if (userMsg.isBlank()) {
            if (voiceModeActive) handler.postDelayed({ startListening() }, 500)
            return
        }
        chat.add("user" to userMsg)
        scope.launch {
            try {
                busy = true
                val tz = TimeZone.getDefault().id
                val req = SessionMessageRequest(sessionId = sessionId, message = userMsg, autoCommit = false, timeZone = tz)
                val res = ApiClient.service.assistantSessionMessage(req)
                val body = if (res.isSuccessful) res.body() else ApiClient.parseSessionError(res.errorBody()?.string())
                if (body != null) {
                    sessionId = body.sessionId
                    chat.add("assistant" to body.reply)
                    sessionDraft = body.draft
                    sessionConflicts = body.conflicts.orEmpty()
                    busy = false
                    
                    // Speak response and continue listening
                    speakAndContinue(body.reply) {
                        if (voiceModeActive && !body.executed) {
                            handler.postDelayed({ startListening() }, 300)
                        }
                    }
                    
                    if (body.executed) {
                        sessionId = null
                        sessionDraft = null
                        sessionConflicts = emptyList()
                    }
                } else {
                    chat.add("assistant" to "Error: no se pudo procesar")
                    busy = false
                    if (voiceModeActive) handler.postDelayed({ startListening() }, 500)
                }
            } catch (e: Exception) {
                chat.add("assistant" to "Error: ${e.message}")
                busy = false
                if (voiceModeActive) handler.postDelayed({ startListening() }, 500)
            }
        }
    }

    // Send text message (non-voice)
    fun sendMessage(userMsg: String) {
        if (userMsg.isBlank()) return
        message = ""
        sendMessageVoice(userMsg)
    }

    // Initialize SpeechRecognizer
    LaunchedEffect(Unit) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { isListening = true }
                    override fun onBeginningOfSpeech() { }
                    override fun onRmsChanged(rmsdB: Float) { }
                    override fun onBufferReceived(buffer: ByteArray?) { }
                    override fun onEndOfSpeech() { isListening = false }
                    
                    override fun onError(error: Int) {
                        isListening = false
                        // Restart listening on timeout or no match (continuous mode)
                        if (voiceModeActive && !isSpeaking && !busy) {
                            handler.postDelayed({ startListening() }, 500)
                        }
                    }
                    
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull() ?: ""
                        partialText = ""
                        if (text.isNotBlank()) {
                            sendMessageVoice(text)
                        } else if (voiceModeActive && !isSpeaking && !busy) {
                            handler.postDelayed({ startListening() }, 500)
                        }
                    }
                    
                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        partialText = matches?.firstOrNull() ?: ""
                    }
                    
                    override fun onEvent(eventType: Int, params: Bundle?) { }
                })
            }
        }
    }

    // Cleanup
    DisposableEffect(Unit) {
        onDispose {
            mediaPlayer?.release()
            speechRecognizer?.destroy()
        }
    }

    // Permission launcher
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && voiceModeActive) {
            startListening()
        }
    }

    fun toggleVoiceMode() {
        if (!voiceModeActive) {
            // Activar modo voz
            if (ContextCompat.checkSelfPermission(context, recordAudioPermission) == PackageManager.PERMISSION_GRANTED) {
                voiceModeActive = true
                startListening()
            } else {
                voiceModeActive = true
                permissionLauncher.launch(recordAudioPermission)
            }
        } else {
            // Desactivar modo voz
            voiceModeActive = false
            isListening = false
            speechRecognizer?.cancel()
            mediaPlayer?.stop()
            isSpeaking = false
        }
    }

    fun commitSession() {
        val sid = sessionId ?: return
        scope.launch {
            try {
                busy = true
                val resp = ApiClient.service.assistantSessionCommit(SessionMessageRequest(sessionId = sid, message = "confirmar", autoCommit = true))
                chat.add("assistant" to resp.reply)
                busy = false
                speakAndContinue(resp.reply) {
                    if (voiceModeActive) handler.postDelayed({ startListening() }, 300)
                }
                sessionId = null
                sessionDraft = null
                sessionConflicts = emptyList()
            } catch (e: Exception) {
                chat.add("assistant" to "Error: ${e.message}")
                busy = false
            }
        }
    }

    fun cancelSession() { sendMessageVoice("cancelar") }

    fun newConversation() {
        sessionId = null
        chat.clear()
        sessionDraft = null
        sessionConflicts = emptyList()
    }

    val scrollState = rememberScrollState()
    
    // Auto-scroll to bottom when new messages arrive
    LaunchedEffect(chat.size) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    Column(Modifier.fillMaxSize()) {
        // Voice mode active indicator
        if (voiceModeActive) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (isListening) MaterialTheme.colorScheme.primaryContainer 
                       else if (isSpeaking) MaterialTheme.colorScheme.secondaryContainer
                       else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (isListening) {
                        Text("🎙️", fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (partialText.isNotBlank()) partialText else "Escuchando...",
                            fontWeight = FontWeight.Medium
                        )
                    } else if (isSpeaking) {
                        Text("🔊", fontSize = 20.sp)
                        Spacer(Modifier.width(8.dp))
                        Text("Hablando...", fontWeight = FontWeight.Medium)
                    } else if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Procesando...", fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // Chat messages area
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            if (chat.isEmpty()) {
                // Welcome message
                Column(
                    Modifier.fillMaxWidth().padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("👋", fontSize = 48.sp)
                    Spacer(Modifier.height(16.dp))
                    Text("¡Hola! Soy tu asistente", fontSize = 20.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Puedo ayudarte a agendar eventos.\nPrueba decir algo como:",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "\"Agenda una reunión con Juan mañana a las 10\"",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    
                    // Big voice button when empty
                    FilledTonalButton(
                        onClick = { toggleVoiceMode() },
                        modifier = Modifier.size(80.dp),
                        shape = RoundedCornerShape(40.dp)
                    ) {
                        Text("🎤", fontSize = 32.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Toca para hablar",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                chat.forEach { (role, text) ->
                    val isUser = role == "user"
                    ChatBubble(text = text, isUser = isUser)
                    Spacer(Modifier.height(8.dp))
                }
            }

            // Draft card (when there's a pending event)
            sessionDraft?.let { d ->
                if (d.title != null) {
                    Spacer(Modifier.height(8.dp))
                    DraftCard(
                        draft = d,
                        conflicts = sessionConflicts,
                        onConfirm = { commitSession() },
                        onCancel = { cancelSession() },
                        busy = busy
                    )
                }
            }

            // Loading indicator (only when not in voice mode)
            if (busy && !voiceModeActive) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Pensando...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Input area at bottom
        Surface(
            modifier = Modifier.fillMaxWidth(),
            tonalElevation = 2.dp
        ) {
            Column(Modifier.padding(12.dp)) {
                // New conversation button
                if (chat.isNotEmpty()) {
                    TextButton(
                        onClick = { newConversation() },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Nueva conversación", fontSize = 12.sp)
                    }
                }
                
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Text input (hidden when voice mode is active)
                    if (!voiceModeActive) {
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            placeholder = { Text("Escribe un mensaje...") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(24.dp),
                            singleLine = false,
                            maxLines = 4
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    
                    // Voice mode toggle button
                    FilledIconButton(
                        onClick = { toggleVoiceMode() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = if (voiceModeActive) MaterialTheme.colorScheme.error 
                                           else MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Text(if (voiceModeActive) "⏹️" else "🎤", fontSize = 24.sp)
                    }
                    
                    // Send button (only when not in voice mode)
                    if (!voiceModeActive && message.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        FilledIconButton(
                            onClick = { sendMessage(message) },
                            enabled = !busy
                        ) {
                            Text("➤")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatBubble(text: String, isUser: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 280.dp)
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(12.dp),
                color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun DraftCard(
    draft: DraftEvent,
    conflicts: List<EventDto>,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    busy: Boolean
) {
    ElevatedCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("📅 Evento pendiente", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            
            draft.title?.let { 
                Text(it, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) 
            }
            
            val start = draft.start?.replace('T', ' ')?.take(16) ?: ""
            val end = draft.end?.replace('T', ' ')?.substringAfter('T')?.take(5) ?: ""
            if (start.isNotBlank()) {
                Text("🕐 $start - $end", fontSize = 14.sp)
            }
            
            draft.location?.takeIf { it.isNotBlank() }?.let {
                Text("📍 $it", fontSize = 14.sp)
            }

            if (conflicts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "⚠️ ${conflicts.size} conflicto(s) detectado(s)",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConfirm,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) { Text("Confirmar") }
                
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !busy,
                    modifier = Modifier.weight(1f)
                ) { Text("Cancelar") }
            }
        }
    }
}

private val fmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")