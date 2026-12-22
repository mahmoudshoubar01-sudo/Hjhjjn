package com.example.core.agent

import com.example.core.quality.ProjectInspector
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Inspects the actual active project directory and builds targeted file-level plans.
 * Never replaces the entire project when a smaller targeted change is sufficient.
 */
object ProjectAwareFeaturePlanner {

    suspend fun snapshotProject(projectRoot: File, projectName: String): ProjectSnapshotSummary {
        val inspector = ProjectInspector()
        val inspection = inspector.inspect(projectRoot)
        val rootPrefix = projectRoot.canonicalPath.trimEnd(File.separatorChar) + File.separator
        val allFiles = projectRoot.walkTopDown()
            .maxDepth(12)
            .filter { it.isFile && !it.path.contains("/.git/") && !it.path.contains("/build/") }
            .take(400)
            .toList()
        val relFiles = allFiles.map { it.canonicalPath.removePrefix(rootPrefix).replace(File.separatorChar, '/') }

        val sourceFiles = relFiles.filter { it.endsWith(".kt") || it.endsWith(".java") }
        val layoutFiles = relFiles.filter { it.endsWith(".xml") && it.contains("/res/layout/") }
        val gradleFiles = relFiles.filter { it.endsWith(".gradle") || it.endsWith(".gradle.kts") }

        val mainAct = sourceFiles.firstOrNull { it.endsWith("MainActivity.kt") || it.endsWith("MainActivity.java") }
        val usesJava = mainAct?.endsWith(".java") == true || (sourceFiles.isNotEmpty() && sourceFiles.all { it.endsWith(".java") })

        val detectedPkg = detectPackageName(projectRoot, mainAct, inspection.packageName)
        val srcRootRel = detectSourceRoot(mainAct, detectedPkg, usesJava)
        val usesCompose = allFiles.any { f ->
            (f.name.endsWith(".gradle") || f.name.endsWith(".gradle.kts") || f.name.endsWith(".kt")) &&
                f.length() < 120_000L &&
                runCatching { f.readText(Charsets.UTF_8).contains("compose", ignoreCase = true) }.getOrDefault(false)
        }

        val depMap: Map<String, List<String>> = inspection.dependencyGraph
            .groupBy({ it.source }, { it.target })

        val lowerRels = relFiles.map { it.lowercase() }
        return ProjectSnapshotSummary(
            projectName = projectName,
            packageName = detectedPkg,
            totalFiles = inspection.totalFiles,
            sourceFiles = sourceFiles,
            layoutFiles = layoutFiles,
            gradleFiles = gradleFiles,
            hasManifest = relFiles.any { it.endsWith("AndroidManifest.xml") },
            hasMainActivity = mainAct != null,
            mainActivityPath = mainAct,
            sourceRootRel = srcRootRel,
            dependencyCount = inspection.dependencies.size,
            dependencies = inspection.dependencies.take(40),
            dependencyMap = depMap,
            usesCompose = usesCompose,
            usesJava = usesJava,
            hasAuthFiles = lowerRels.any { it.contains("auth") || it.contains("login") || it.contains("register") },
            hasNavigation = lowerRels.any { it.contains("navigation") || it.contains("navhost") },
            hasDatabase = lowerRels.any { it.contains("database") || it.contains("dao") || it.contains("room") },
            hasNetwork = lowerRels.any { it.contains("api") || it.contains("retrofit") || it.contains("okhttp") },
        )
    }

    private fun detectPackageName(projectRoot: File, mainActRel: String?, fallbackAppId: String): String {
        if (mainActRel != null) {
            val file = File(projectRoot, mainActRel)
            val pkgLine = runCatching {
                file.useLines { seq -> seq.firstOrNull { it.trim().startsWith("package ") } }
            }.getOrNull()
            if (pkgLine != null) {
                val clean = pkgLine.trim().removePrefix("package ").trim().trimEnd(';').trim()
                if (clean.matches(Regex("[a-zA-Z_][a-zA-Z0-9_.]*"))) return clean
            }
        }
        return if (fallbackAppId.contains('.')) fallbackAppId else "com.example.app"
    }

    private fun detectSourceRoot(mainActRel: String?, packageName: String, usesJava: Boolean): String {
        if (mainActRel != null) {
            val dir = mainActRel.substringBeforeLast('/', "")
            if (dir.isNotEmpty()) return dir
        }
        val pkgPath = packageName.replace('.', '/')
        return if (usesJava) "app/src/main/java/$pkgPath" else "app/src/main/java/$pkgPath"
    }

    fun buildLocalPlan(
        prompt: String,
        projectRoot: File,
        snapshot: ProjectSnapshotSummary,
    ): Pair<String, List<AgentFileOperation>> {
        val lower = prompt.lowercase()
        val ops = mutableListOf<AgentFileOperation>()

        // Always inspect core config files first so activity logs reflect real reads
        snapshot.mainActivityPath?.let {
            ops.add(readOp(it, "Inspect existing entry point and architecture"))
        }
        snapshot.gradleFiles.firstOrNull { it.contains("app/") }?.let {
            ops.add(readOp(it, "Inspect module dependencies and build config"))
        }
        if (snapshot.hasManifest) {
            ops.add(readOp("app/src/main/AndroidManifest.xml", "Verify permissions and components"))
        }

        val summary: String
        when {
            lower.contains("login") || lower.contains("register") || lower.contains("auth") ||
                lower.contains("sign in") || lower.contains("signup") ||
                lower.contains("تسجيل") || lower.contains("دخول") || lower.contains("حساب") -> {
                summary = "Local Planner: Add clean MVVM Authentication system (Login, Register, Validation, Repository, ViewModel) in package ${snapshot.packageName}."
                ops.addAll(buildAuthFeatureOps(projectRoot, snapshot))
            }
            lower.contains("settings") || lower.contains("profile") ||
                lower.contains("إعدادات") || lower.contains("الاعدادات") || lower.contains("ملف شخصي") -> {
                summary = "Local Planner: Add Settings & Profile screen with ViewModel state in package ${snapshot.packageName}."
                ops.addAll(buildSettingsFeatureOps(snapshot))
            }
            lower.contains("database") || lower.contains("room") || lower.contains("storage") ||
                lower.contains("note") || lower.contains("todo") ||
                lower.contains("قاعدة بيانات") || lower.contains("ملاحظ") || lower.contains("مهام") -> {
                summary = "Local Planner: Add Repository & local data model layer in package ${snapshot.packageName}."
                ops.addAll(buildDataLayerOps(snapshot))
            }
            lower.contains("api") || lower.contains("network") || lower.contains("retrofit") || lower.contains("http") ||
                lower.contains("شبكة") || lower.contains("انترنت") -> {
                summary = "Local Planner: Add safe HttpURLConnection API client with timeouts in package ${snapshot.packageName}."
                ops.addAll(buildNetworkFeatureOps(snapshot))
            }
            lower.contains("fix") || lower.contains("repair") || lower.contains("audit") ||
                lower.contains("check") || lower.contains("test") || lower.contains("bug") ||
                lower.contains("إصلاح") || lower.contains("اصلاح") || lower.contains("فحص") || lower.contains("اختبار") -> {
                summary = "Local Planner: Run full inspection, static analysis, and automated safe self-repair without speculative rewrites."
            }
            else -> {
                val safeFeatureName = extractFeatureName(prompt)
                summary = "Local Planner: Scaffold clean Compose feature '$safeFeatureName' (Screen) in package ${snapshot.packageName}. Load a local coding GGUF model for custom free-form generation."
                ops.addAll(buildGenericFeatureOps(snapshot, safeFeatureName, prompt))
            }
        }
        return summary to ops
    }

    fun tryParseRemotePlan(rawResponse: String): Pair<String, List<AgentFileOperation>>? {
        return runCatching {
            val start = rawResponse.indexOf('{')
            val end = rawResponse.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            val json = JSONObject(rawResponse.substring(start, end + 1))
            val summary = json.optString("summary", "Remote AI planned project modifications.")
            val arr = json.optJSONArray("operations") ?: return null
            val ops = mutableListOf<AgentFileOperation>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val typeStr = o.optString("type", o.optString("operation_type", "UPDATE_FILE")).uppercase()
                val type = runCatching { AgentFileOpType.valueOf(typeStr) }.getOrNull() ?: continue
                val rel = o.optString("relative_path", o.optString("path", "")).trim()
                if (rel.isBlank()) continue
                val expStr = o.optString("expected_state", "ANY").uppercase()
                val expectedState = runCatching { ExpectedFileState.valueOf(expStr) }.getOrDefault(ExpectedFileState.ANY)
                ops.add(
                    AgentFileOperation(
                        id = "op_${UUID.randomUUID().toString().take(8)}",
                        type = type,
                        relativePath = rel,
                        targetPath = o.optString("target_path", ""),
                        expectedState = expectedState,
                        searchText = o.optString("search_text", ""),
                        content = o.optString("content", ""),
                        reason = o.optString("reason", "Planned by remote AI"),
                    )
                )
            }
            if (ops.isEmpty()) null else summary to ops
        }.getOrNull()
    }

    private fun readOp(rel: String, reason: String) = AgentFileOperation(
        id = "read_${UUID.randomUUID().toString().take(6)}",
        type = AgentFileOpType.READ_FILE,
        relativePath = rel,
        expectedState = ExpectedFileState.EXISTS,
        reason = reason,
    )

    private fun createOp(rel: String, content: String, reason: String) = AgentFileOperation(
        id = "create_${UUID.randomUUID().toString().take(6)}",
        type = AgentFileOpType.CREATE_FILE,
        relativePath = rel,
        expectedState = ExpectedFileState.ANY,
        content = content,
        reason = reason,
    )

    private fun buildAuthFeatureOps(
        projectRoot: File,
        snapshot: ProjectSnapshotSummary,
    ): List<AgentFileOperation> {
        val pkg = snapshot.packageName
        val baseDir = "${snapshot.sourceRootRel}/auth"
        val ops = mutableListOf(
            AgentFileOperation(
                id = "dir_auth",
                type = AgentFileOpType.CREATE_DIRECTORY,
                relativePath = baseDir,
                reason = "Create authentication package folder",
            ),
            createOp(
                "$baseDir/AuthModels.kt",
                """
                package $pkg.auth

                data class AuthUser(
                    val id: String,
                    val fullName: String,
                    val email: String,
                )

                sealed class AuthUiState {
                    data object SignedOut : AuthUiState()
                    data object Loading : AuthUiState()
                    data class Authenticated(val user: AuthUser) : AuthUiState()
                    data class Error(val message: String) : AuthUiState()
                }

                data class AuthFormState(
                    val fullName: String = "",
                    val email: String = "",
                    val password: String = "",
                    val confirmPassword: String = "",
                    val isPasswordVisible: Boolean = false,
                    val validationError: String? = null,
                )
                """.trimIndent() + "\n",
                "Add authentication domain & UI state models",
            ),
            createOp(
                "$baseDir/AuthRepository.kt",
                """
                package $pkg.auth

                import kotlinx.coroutines.delay
                import java.security.MessageDigest
                import java.util.UUID

                /**
                 * Local-safe authentication contract. Replace backing store with your
                 * real backend or Identity Provider before shipping to production.
                 */
                class AuthRepository {
                    private data class StoredAccount(
                        val id: String,
                        val fullName: String,
                        val email: String,
                        val passwordHash: String,
                    )

                    private val accounts = mutableMapOf<String, StoredAccount>()

                    suspend fun register(fullName: String, email: String, password: String): Result<AuthUser> {
                        delay(250)
                        val normalized = email.trim().lowercase()
                        if (fullName.isBlank()) return Result.failure(IllegalArgumentException("Full name is required."))
                        if (!isValidEmail(normalized)) return Result.failure(IllegalArgumentException("Enter a valid email address."))
                        if (password.length < 8) return Result.failure(IllegalArgumentException("Password must be at least 8 characters."))
                        if (accounts.containsKey(normalized)) return Result.failure(IllegalStateException("An account with this email already exists."))

                        val account = StoredAccount(
                            id = UUID.randomUUID().toString(),
                            fullName = fullName.trim(),
                            email = normalized,
                            passwordHash = hashPassword(password),
                        )
                        accounts[normalized] = account
                        return Result.success(AuthUser(account.id, account.fullName, account.email))
                    }

                    suspend fun login(email: String, password: String): Result<AuthUser> {
                        delay(200)
                        val normalized = email.trim().lowercase()
                        if (!isValidEmail(normalized)) return Result.failure(IllegalArgumentException("Enter a valid email address."))
                        val account = accounts[normalized]
                            ?: return Result.failure(IllegalStateException("No account found for this email."))
                        if (account.passwordHash != hashPassword(password)) {
                            return Result.failure(IllegalArgumentException("Incorrect password."))
                        }
                        return Result.success(AuthUser(account.id, account.fullName, account.email))
                    }

                    private fun isValidEmail(email: String): Boolean =
                        Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\$").matches(email)

                    private fun hashPassword(raw: String): String {
                        val md = MessageDigest.getInstance("SHA-256")
                        return md.digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
                    }
                }
                """.trimIndent() + "\n",
                "Add AuthRepository with email validation and SHA-256 hashing",
            ),
            createOp(
                "$baseDir/AuthViewModel.kt",
                """
                package $pkg.auth

                import androidx.lifecycle.ViewModel
                import androidx.lifecycle.viewModelScope
                import kotlinx.coroutines.flow.MutableStateFlow
                import kotlinx.coroutines.flow.StateFlow
                import kotlinx.coroutines.flow.asStateFlow
                import kotlinx.coroutines.flow.update
                import kotlinx.coroutines.launch

                class AuthViewModel(
                    private val repository: AuthRepository = AuthRepository(),
                ) : ViewModel() {

                    private val _uiState = MutableStateFlow<AuthUiState>(AuthUiState.SignedOut)
                    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

                    private val _form = MutableStateFlow(AuthFormState())
                    val form: StateFlow<AuthFormState> = _form.asStateFlow()

                    fun updateFullName(value: String) = _form.update { it.copy(fullName = value, validationError = null) }
                    fun updateEmail(value: String) = _form.update { it.copy(email = value, validationError = null) }
                    fun updatePassword(value: String) = _form.update { it.copy(password = value, validationError = null) }
                    fun updateConfirmPassword(value: String) = _form.update { it.copy(confirmPassword = value, validationError = null) }
                    fun togglePasswordVisibility() = _form.update { it.copy(isPasswordVisible = !it.isPasswordVisible) }

                    fun signIn() {
                        val current = _form.value
                        if (current.email.isBlank() || current.password.isBlank()) {
                            _form.update { it.copy(validationError = "Email and password are required.") }
                            return
                        }
                        viewModelScope.launch {
                            _uiState.value = AuthUiState.Loading
                            repository.login(current.email, current.password)
                                .onSuccess { _uiState.value = AuthUiState.Authenticated(it) }
                                .onFailure { _uiState.value = AuthUiState.Error(it.message ?: "Sign in failed.") }
                        }
                    }

                    fun register() {
                        val current = _form.value
                        if (current.password != current.confirmPassword) {
                            _form.update { it.copy(validationError = "Passwords do not match.") }
                            return
                        }
                        viewModelScope.launch {
                            _uiState.value = AuthUiState.Loading
                            repository.register(current.fullName, current.email, current.password)
                                .onSuccess { _uiState.value = AuthUiState.Authenticated(it) }
                                .onFailure { _uiState.value = AuthUiState.Error(it.message ?: "Registration failed.") }
                        }
                    }

                    fun signOut() {
                        _uiState.value = AuthUiState.SignedOut
                        _form.value = AuthFormState()
                    }
                }
                """.trimIndent() + "\n",
                "Add AuthViewModel with StateFlow validation and actions",
            ),
            createOp(
                "$baseDir/LoginScreen.kt",
                """
                package $pkg.auth

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Alignment
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.text.input.PasswordVisualTransformation
                import androidx.compose.ui.text.input.VisualTransformation
                import androidx.compose.ui.unit.dp

                @Composable
                fun LoginScreen(
                    uiState: AuthUiState,
                    form: AuthFormState,
                    onEmailChange: (String) -> Unit,
                    onPasswordChange: (String) -> Unit,
                    onToggleVisibility: () -> Unit,
                    onSignIn: () -> Unit,
                    onNavigateToRegister: () -> Unit,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Sign In", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(8.dp))
                        Text("Access your account securely", style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(24.dp))
                        OutlinedTextField(
                            value = form.email,
                            onValueChange = onEmailChange,
                            label = { Text("Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = form.password,
                            onValueChange = onPasswordChange,
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = if (form.isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = onToggleVisibility) {
                                    Text(if (form.isPasswordVisible) "Hide" else "Show")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val err = form.validationError ?: (uiState as? AuthUiState.Error)?.message
                        if (err != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = onSignIn,
                            enabled = uiState !is AuthUiState.Loading,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            if (uiState is AuthUiState.Loading) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Sign In")
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onNavigateToRegister, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Create an account")
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Create Material 3 LoginScreen composable",
            ),
            createOp(
                "$baseDir/RegisterScreen.kt",
                """
                package $pkg.auth

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Alignment
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.text.input.PasswordVisualTransformation
                import androidx.compose.ui.unit.dp

                @Composable
                fun RegisterScreen(
                    uiState: AuthUiState,
                    form: AuthFormState,
                    onFullNameChange: (String) -> Unit,
                    onEmailChange: (String) -> Unit,
                    onPasswordChange: (String) -> Unit,
                    onConfirmPasswordChange: (String) -> Unit,
                    onRegister: () -> Unit,
                    onBackToLogin: () -> Unit,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Create Account", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(20.dp))
                        OutlinedTextField(
                            value = form.fullName,
                            onValueChange = onFullNameChange,
                            label = { Text("Full Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = form.email,
                            onValueChange = onEmailChange,
                            label = { Text("Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = form.password,
                            onValueChange = onPasswordChange,
                            label = { Text("Password (8+ chars)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = form.confirmPassword,
                            onValueChange = onConfirmPasswordChange,
                            label = { Text("Confirm Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val err = form.validationError ?: (uiState as? AuthUiState.Error)?.message
                        if (err != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = onRegister,
                            enabled = uiState !is AuthUiState.Loading,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Text("Create Account")
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onBackToLogin, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("Back to Sign In")
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Create Material 3 RegisterScreen composable",
            ),
            createOp(
                "$baseDir/AuthNavigation.kt",
                """
                package $pkg.auth

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Alignment
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.unit.dp

                enum class AuthRoute { LOGIN, REGISTER }

                @Composable
                fun AuthFlowHost(
                    viewModel: AuthViewModel,
                    onAuthenticatedContent: @Composable (AuthUser, () -> Unit) -> Unit,
                ) {
                    val uiState by viewModel.uiState.collectAsState()
                    val form by viewModel.form.collectAsState()
                    var route by remember { mutableStateOf(AuthRoute.LOGIN) }

                    when (val state = uiState) {
                        is AuthUiState.Authenticated -> onAuthenticatedContent(state.user) {
                            viewModel.signOut()
                            route = AuthRoute.LOGIN
                        }
                        else -> when (route) {
                            AuthRoute.LOGIN -> LoginScreen(
                                uiState = state,
                                form = form,
                                onEmailChange = viewModel::updateEmail,
                                onPasswordChange = viewModel::updatePassword,
                                onToggleVisibility = viewModel::togglePasswordVisibility,
                                onSignIn = viewModel::signIn,
                                onNavigateToRegister = { route = AuthRoute.REGISTER },
                            )
                            AuthRoute.REGISTER -> RegisterScreen(
                                uiState = state,
                                form = form,
                                onFullNameChange = viewModel::updateFullName,
                                onEmailChange = viewModel::updateEmail,
                                onPasswordChange = viewModel::updatePassword,
                                onConfirmPasswordChange = viewModel::updateConfirmPassword,
                                onRegister = viewModel::register,
                                onBackToLogin = { route = AuthRoute.LOGIN },
                            )
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Add AuthFlowHost navigation router connecting Login, Register, and signed-in content",
            ),
        )

        // Targeted check: only propose unit tests for AuthRepository
        val testPath = "app/src/test/java/${pkg.replace('.', '/')}/AuthRepositoryTest.kt"
        ops.add(
            createOp(
                testPath,
                """
                package $pkg

                import $pkg.auth.AuthRepository
                import kotlinx.coroutines.runBlocking
                import org.junit.Assert.assertTrue
                import org.junit.Test

                class AuthRepositoryTest {
                    @Test
                    fun registerAndLogin_roundTripSucceeds() = runBlocking {
                        val repo = AuthRepository()
                        val reg = repo.register("Alex Mercer", "alex@example.com", "StrongPass1")
                        assertTrue(reg.isSuccess)
                        val login = repo.login("alex@example.com", "StrongPass1")
                        assertTrue(login.isSuccess)
                    }
                }
                """.trimIndent() + "\n",
                "Add unit tests for AuthRepository registration and login validation",
            )
        )

        // Add subtle integration note to existing README if present, without breaking MainActivity
        val readme = File(projectRoot, "README.md")
        if (readme.exists()) {
            ops.add(
                AgentFileOperation(
                    id = "doc_auth",
                    type = AgentFileOpType.APPEND_FILE,
                    relativePath = "README.md",
                    content = "\n## Authentication Module\nAdded `$baseDir/AuthFlowHost.kt` with LoginScreen, RegisterScreen, AuthViewModel, and AuthRepository.\nWire `AuthFlowHost(viewModel = remember { AuthViewModel() }) { user, onSignOut -> ... }` in `MainActivity.kt`.\n",
                    reason = "Document AuthFlowHost integration steps",
                )
            )
        }
        return ops
    }

    private fun buildSettingsFeatureOps(snapshot: ProjectSnapshotSummary): List<AgentFileOperation> {
        val pkg = snapshot.packageName
        val baseDir = "${snapshot.sourceRootRel}/settings"
        return listOf(
            AgentFileOperation("dir_settings", AgentFileOpType.CREATE_DIRECTORY, baseDir, reason = "Create settings package"),
            createOp(
                "$baseDir/SettingsScreen.kt",
                """
                package $pkg.settings

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Alignment
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.unit.dp

                @Composable
                fun SettingsScreen(
                    darkMode: Boolean,
                    notificationsEnabled: Boolean,
                    onDarkModeChange: (Boolean) -> Unit,
                    onNotificationsChange: (Boolean) -> Unit,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Settings", style = MaterialTheme.typography.headlineMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Dark Theme")
                            Switch(checked = darkMode, onCheckedChange = onDarkModeChange)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Notifications")
                            Switch(checked = notificationsEnabled, onCheckedChange = onNotificationsChange)
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Create Material 3 SettingsScreen",
            ),
        )
    }

    private fun buildDataLayerOps(snapshot: ProjectSnapshotSummary): List<AgentFileOperation> {
        val pkg = snapshot.packageName
        val baseDir = "${snapshot.sourceRootRel}/data"
        return listOf(
            AgentFileOperation("dir_data", AgentFileOpType.CREATE_DIRECTORY, baseDir, reason = "Create data package"),
            createOp(
                "$baseDir/ItemRepository.kt",
                """
                package $pkg.data

                import kotlinx.coroutines.flow.MutableStateFlow
                import kotlinx.coroutines.flow.StateFlow
                import kotlinx.coroutines.flow.asStateFlow
                import kotlinx.coroutines.flow.update
                import java.util.UUID

                data class RecordItem(
                    val id: String = UUID.randomUUID().toString(),
                    val title: String,
                    val completed: Boolean = false,
                    val updatedAt: Long = System.currentTimeMillis(),
                )

                class ItemRepository {
                    private val _items = MutableStateFlow<List<RecordItem>>(emptyList())
                    val items: StateFlow<List<RecordItem>> = _items.asStateFlow()

                    fun add(title: String) {
                        if (title.isBlank()) return
                        _items.update { it + RecordItem(title = title.trim()) }
                    }

                    fun toggle(id: String) {
                        _items.update { list ->
                            list.map { if (it.id == id) it.copy(completed = !it.completed, updatedAt = System.currentTimeMillis()) else it }
                        }
                    }

                    fun delete(id: String) {
                        _items.update { list -> list.filterNot { it.id == id } }
                    }
                }
                """.trimIndent() + "\n",
                "Create reactive ItemRepository CRUD layer",
            ),
        )
    }

    private fun buildNetworkFeatureOps(snapshot: ProjectSnapshotSummary): List<AgentFileOperation> {
        val pkg = snapshot.packageName
        val baseDir = "${snapshot.sourceRootRel}/network"
        return listOf(
            AgentFileOperation("dir_net", AgentFileOpType.CREATE_DIRECTORY, baseDir, reason = "Create network package"),
            createOp(
                "$baseDir/ApiClient.kt",
                """
                package $pkg.network

                import kotlinx.coroutines.Dispatchers
                import kotlinx.coroutines.withContext
                import java.net.HttpURLConnection
                import java.net.URL

                class ApiClient(private val baseUrl: String) {
                    suspend fun get(path: String): Result<String> = withContext(Dispatchers.IO) {
                        runCatching {
                            val url = URL(baseUrl.trimEnd('/') + "/" + path.trimStart('/'))
                            val conn = (url.openConnection() as HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 15_000
                                readTimeout = 20_000
                            }
                            conn.inputStream.bufferedReader().use { it.readText() }
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Create timeout-safe ApiClient using standard HttpURLConnection",
            ),
        )
    }

    private fun buildGenericFeatureOps(
        snapshot: ProjectSnapshotSummary,
        featureName: String,
        prompt: String,
    ): List<AgentFileOperation> {
        val pkg = snapshot.packageName
        val lowerPkg = featureName.lowercase()
        val baseDir = "${snapshot.sourceRootRel}/$lowerPkg"
        val cleanPrompt = prompt.replace("*/", "").take(160)
        return listOf(
            AgentFileOperation("dir_$lowerPkg", AgentFileOpType.CREATE_DIRECTORY, baseDir, reason = "Create feature directory"),
            createOp(
                "$baseDir/${featureName}Screen.kt",
                """
                package $pkg.$lowerPkg

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.unit.dp

                /* Generated by CodeForge Live Agent for request: $cleanPrompt */
                @Composable
                fun ${featureName}Screen() {
                    var statusText by remember { mutableStateOf("$featureName ready") }
                    Column(
                        modifier = Modifier.fillMaxSize().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("$featureName", style = MaterialTheme.typography.headlineMedium)
                        Text(statusText, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = { statusText = "Updated at " + System.currentTimeMillis() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text("Run Action")
                        }
                    }
                }
                """.trimIndent() + "\n",
                "Create Compose feature screen $featureName",
            ),
        )
    }

    private fun extractFeatureName(prompt: String): String {
        val words = prompt.replace(Regex("[^A-Za-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it.lowercase() !in setOf("add", "create", "build", "make", "implement", "with", "for", "the", "and", "app", "screen", "feature", "system", "professional", "new") }
        val chosen = words.firstOrNull() ?: "Feature"
        return chosen.replaceFirstChar { it.uppercaseChar() }.take(20)
    }
}
