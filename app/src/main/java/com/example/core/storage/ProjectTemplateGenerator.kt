package com.example.core.storage

import com.example.core.model.TemplateType
import java.io.File

object ProjectTemplateGenerator {

    fun generate(
        projectRoot: File,
        projectName: String,
        packageName: String,
        template: TemplateType,
    ): Int {
        val files = buildFileMap(projectName, packageName, template)
        projectRoot.mkdirs()
        files.forEach { (relPath, content) ->
            val target = File(projectRoot, relPath)
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
        }
        return files.size
    }

    fun buildFileMap(
        projectName: String,
        packageName: String,
        template: TemplateType,
    ): Map<String, String> {
        val pkgPath = packageName.replace('.', '/')
        return when (template) {
            TemplateType.ANDROID_COMPOSE -> linkedMapOf(
                "settings.gradle.kts" to """
                    pluginManagement {
                        repositories {
                            google()
                            mavenCentral()
                            gradlePluginPortal()
                        }
                    }
                    dependencyResolutionManagement {
                        repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                        repositories {
                            google()
                            mavenCentral()
                        }
                    }
                    rootProject.name = "$projectName"
                    include(":app")
                """.trimIndent(),
                "build.gradle.kts" to """
                    plugins {
                        id("com.android.application") version "8.9.1" apply false
                        id("org.jetbrains.kotlin.android") version "2.1.20" apply false
                        id("org.jetbrains.kotlin.plugin.compose") version "2.1.20" apply false
                    }
                """.trimIndent(),
                "gradle.properties" to """
                    org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
                    android.useAndroidX=true
                    kotlin.code.style=official
                    android.nonTransitiveRClass=true
                """.trimIndent(),
                "app/build.gradle.kts" to """
                    plugins {
                        id("com.android.application")
                        id("org.jetbrains.kotlin.android")
                        id("org.jetbrains.kotlin.plugin.compose")
                    }

                    android {
                        namespace = "$packageName"
                        compileSdk = 35

                        defaultConfig {
                            applicationId = "$packageName"
                            minSdk = 26
                            targetSdk = 35
                            versionCode = 1
                            versionName = "1.0.0"
                        }

                        buildFeatures {
                            compose = true
                        }
                        compileOptions {
                            sourceCompatibility = JavaVersion.VERSION_17
                            targetCompatibility = JavaVersion.VERSION_17
                        }
                        kotlinOptions {
                            jvmTarget = "17"
                        }
                    }

                    dependencies {
                        implementation(platform("androidx.compose:compose-bom:2025.03.00"))
                        implementation("androidx.core:core-ktx:1.15.0")
                        implementation("androidx.activity:activity-compose:1.10.1")
                        implementation("androidx.compose.material3:material3")
                        implementation("androidx.compose.ui:ui")
                        implementation("androidx.compose.ui:ui-tooling-preview")
                    }
                """.trimIndent(),
                "app/src/main/AndroidManifest.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application
                            android:allowBackup="true"
                            android:label="@string/app_name"
                            android:supportsRtl="true"
                            android:theme="@android:style/Theme.Material.NoActionBar">
                            <activity
                                android:name=".MainActivity"
                                android:exported="true">
                                <intent-filter>
                                    <action android:name="android.intent.action.MAIN" />
                                    <category android:name="android.intent.category.LAUNCHER" />
                                </intent-filter>
                            </activity>
                        </application>
                    </manifest>
                """.trimIndent(),
                "app/src/main/res/values/strings.xml" to """
                    <resources>
                        <string name="app_name">$projectName</string>
                        <string name="welcome_title">Built with CodeForge IDE</string>
                    </resources>
                """.trimIndent(),
                "app/src/main/res/layout/activity_preview.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:orientation="vertical"
                        android:padding="20dp">
                        <TextView
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:text="$projectName"
                            android:textSize="22sp"
                            android:textColor="#22D3EE" />
                        <Button
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:text="Launch Action" />
                    </LinearLayout>
                """.trimIndent(),
                "app/src/main/java/$pkgPath/MainActivity.kt" to """
                    package $packageName

                    import android.os.Bundle
                    import androidx.activity.ComponentActivity
                    import androidx.activity.compose.setContent
                    import androidx.compose.foundation.layout.*
                    import androidx.compose.material3.*
                    import androidx.compose.runtime.*
                    import androidx.compose.ui.Alignment
                    import androidx.compose.ui.Modifier
                    import androidx.compose.ui.unit.dp

                    class MainActivity : ComponentActivity() {
                        override fun onCreate(savedInstanceState: Bundle?) {
                            super.onCreate(savedInstanceState)
                            setContent {
                                MaterialTheme(colorScheme = darkColorScheme()) {
                                    ForgeCounterScreen(title = "$projectName")
                                }
                            }
                        }
                    }

                    @Composable
                    fun ForgeCounterScreen(title: String) {
                        var count by remember { mutableIntStateOf(0) }
                        Surface(modifier = Modifier.fillMaxSize()) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(text = title, style = MaterialTheme.typography.headlineMedium)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(text = "Taps: ${'$'}count", style = MaterialTheme.typography.titleLarge)
                                Spacer(modifier = Modifier.height(20.dp))
                                Button(onClick = { count++ }) {
                                    Text("Increment")
                                }
                            }
                        }
                    }
                """.trimIndent(),
                "README.md" to """
                    # $projectName

                    Android Jetpack Compose project generated by **CodeForge IDE**.

                    - Package: `$packageName`
                    - Language: Kotlin + Material 3 Compose
                    - Build: Open SDK Manager for on-device toolchain or run `./gradlew assembleDebug`.
                """.trimIndent(),
            )

            TemplateType.ANDROID_JAVA_XML -> linkedMapOf(
                "settings.gradle.kts" to "rootProject.name = \"$projectName\"\ninclude(\":app\")\n",
                "build.gradle.kts" to "plugins {\n    id(\"com.android.application\") version \"8.9.1\" apply false\n}\n",
                "app/build.gradle.kts" to """
                    plugins {
                        id("com.android.application")
                    }
                    android {
                        namespace = "$packageName"
                        compileSdk = 35
                        defaultConfig {
                            applicationId = "$packageName"
                            minSdk = 24
                            targetSdk = 35
                            versionCode = 1
                            versionName = "1.0"
                        }
                    }
                """.trimIndent(),
                "app/src/main/AndroidManifest.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <application android:label="$projectName">
                            <activity android:name=".MainActivity" android:exported="true">
                                <intent-filter>
                                    <action android:name="android.intent.action.MAIN" />
                                    <category android:name="android.intent.category.LAUNCHER" />
                                </intent-filter>
                            </activity>
                        </application>
                    </manifest>
                """.trimIndent(),
                "app/src/main/java/$pkgPath/MainActivity.java" to """
                    package $packageName;

                    import android.app.Activity;
                    import android.os.Bundle;
                    import android.widget.Button;
                    import android.widget.TextView;

                    public class MainActivity extends Activity {
                        private int clicks = 0;

                        @Override
                        protected void onCreate(Bundle savedInstanceState) {
                            super.onCreate(savedInstanceState);
                            setContentView(R.layout.activity_main);
                            TextView label = findViewById(R.id.title_text);
                            Button btn = findViewById(R.id.action_button);
                            btn.setOnClickListener(v -> {
                                clicks++;
                                label.setText("Clicks: " + clicks);
                            });
                        }
                    }
                """.trimIndent(),
                "app/src/main/res/layout/activity_main.xml" to """
                    <?xml version="1.0" encoding="utf-8"?>
                    <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:orientation="vertical"
                        android:padding="24dp">
                        <TextView
                            android:id="@+id/title_text"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:text="Hello from $projectName"
                            android:textSize="20sp"
                            android:textColor="#E6EDF3" />
                        <Button
                            android:id="@+id/action_button"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:text="Tap Me" />
                    </LinearLayout>
                """.trimIndent(),
            )

            TemplateType.KOTLIN_CONSOLE -> linkedMapOf(
                "build.gradle.kts" to """
                    plugins {
                        kotlin("jvm") version "2.1.20"
                        application
                    }
                    application {
                        mainClass.set("$packageName.MainKt")
                    }
                """.trimIndent(),
                "src/main/kotlin/$pkgPath/Main.kt" to """
                    package $packageName

                    fun main(args: Array<String>) {
                        println("Welcome to $projectName!")
                        val items = listOf("Kotlin", "Gradle", "CodeForge IDE")
                        items.forEachIndexed { index, item ->
                            println("${'$'}{index + 1}. ${'$'}item")
                        }
                    }
                """.trimIndent(),
                "README.md" to "# $projectName\n\nKotlin CLI project created in CodeForge IDE.\n",
            )

            TemplateType.PHP_ECOMMERCE -> linkedMapOf(
                "index.php" to """
                    <?php
                    require_once __DIR__ . '/includes/config.php';
                    require_once __DIR__ . '/includes/header.php';
                    ${'$'}products = [
                        ['id' => 1, 'name' => 'Mechanical Keycap Set', 'price' => 49.00],
                        ['id' => 2, 'name' => 'USB-C Dev Dock', 'price' => 79.00],
                        ['id' => 3, 'name' => 'OLED Desk Lamp', 'price' => 39.00],
                    ];
                    ?>
                    <main class="container">
                        <h1><?= htmlspecialchars(APP_NAME) ?></h1>
                        <section class="grid">
                            <?php foreach (${'$'}products as ${'$'}item): ?>
                                <article class="card">
                                    <h3><?= htmlspecialchars(${'$'}item['name']) ?></h3>
                                    <p class="price">${'$'}<?= number_format(${'$'}item['price'], 2) ?></p>
                                    <button onclick="addToCart(<?= ${'$'}item['id'] ?>)">Add to Cart</button>
                                </article>
                            <?php endforeach; ?>
                        </section>
                    </main>
                    <?php require_once __DIR__ . '/includes/footer.php'; ?>
                """.trimIndent(),
                "includes/config.php" to """
                    <?php
                    define('APP_NAME', '$projectName');
                    define('DB_HOST', getenv('DB_HOST') ?: '127.0.0.1');
                    define('DB_NAME', getenv('DB_NAME') ?: 'mystore');
                    define('DB_USER', getenv('DB_USER') ?: 'root');
                    define('DB_PASS', getenv('DB_PASS') ?: '');
                """.trimIndent(),
                "includes/header.php" to """
                    <!DOCTYPE html>
                    <html lang="en">
                    <head>
                        <meta charset="UTF-8" />
                        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                        <title><?= htmlspecialchars(APP_NAME) ?></title>
                        <link rel="stylesheet" href="assets/css/style.css" />
                    </head>
                    <body>
                    <header class="topbar">
                        <strong><?= htmlspecialchars(APP_NAME) ?></strong>
                        <span id="cart-badge">Cart (0)</span>
                    </header>
                """.trimIndent(),
                "includes/footer.php" to """
                    <footer class="footer">© <?= date('Y') ?> <?= htmlspecialchars(APP_NAME) ?></footer>
                    <script src="assets/js/app.js"></script>
                    </body>
                    </html>
                """.trimIndent(),
                "admin/dashboard.php" to """
                    <?php
                    require_once __DIR__ . '/../includes/config.php';
                    echo '<h1>' . htmlspecialchars(APP_NAME) . ' Admin</h1>';
                    echo '<p>Configure database credentials via environment variables before deployment.</p>';
                """.trimIndent(),
                "assets/css/style.css" to """
                    :root { --bg: #0b0f14; --card: #17202b; --accent: #22d3ee; --text: #e6edf3; }
                    body { margin: 0; font-family: system-ui, sans-serif; background: var(--bg); color: var(--text); }
                    .topbar, .footer { padding: 16px 24px; background: #111821; display: flex; justify-content: space-between; }
                    .container { max-width: 960px; margin: 0 auto; padding: 24px; }
                    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 16px; }
                    .card { background: var(--card); padding: 20px; border-radius: 14px; border: 1px solid #2b3a4a; }
                    .price { color: var(--accent); font-weight: 700; font-size: 1.2rem; }
                    button { background: var(--accent); color: #002027; border: 0; padding: 10px 14px; border-radius: 8px; font-weight: 600; cursor: pointer; }
                """.trimIndent(),
                "assets/js/app.js" to """
                    const cart = [];
                    function addToCart(productId) {
                        cart.push(productId);
                        const badge = document.getElementById('cart-badge');
                        if (badge) badge.textContent = `Cart (${'$'}{cart.length})`;
                    }
                """.trimIndent(),
                "database/schema.sql" to """
                    CREATE TABLE IF NOT EXISTS products (
                        id INT AUTO_INCREMENT PRIMARY KEY,
                        name VARCHAR(120) NOT NULL,
                        price DECIMAL(10, 2) NOT NULL,
                        stock INT NOT NULL DEFAULT 0,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    );

                    CREATE TABLE IF NOT EXISTS orders (
                        id INT AUTO_INCREMENT PRIMARY KEY,
                        customer_email VARCHAR(160) NOT NULL,
                        total_amount DECIMAL(10, 2) NOT NULL,
                        status VARCHAR(32) NOT NULL DEFAULT 'pending',
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    );
                """.trimIndent(),
            )

            TemplateType.WEB_STARTER -> linkedMapOf(
                "index.html" to """
                    <!DOCTYPE html>
                    <html lang="en">
                    <head>
                        <meta charset="UTF-8" />
                        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                        <title>$projectName</title>
                        <link rel="stylesheet" href="css/style.css" />
                    </head>
                    <body>
                        <main>
                            <h1>$projectName</h1>
                            <p>Forged on Android with CodeForge IDE.</p>
                            <button id="ping-btn">Run Script</button>
                            <p id="status"></p>
                        </main>
                        <script src="js/app.js"></script>
                    </body>
                    </html>
                """.trimIndent(),
                "css/style.css" to """
                    body { font-family: system-ui; background: #0b0f14; color: #e6edf3; padding: 32px; }
                    button { background: #22d3ee; color: #002027; border: none; padding: 12px 18px; border-radius: 10px; font-weight: 700; }
                """.trimIndent(),
                "js/app.js" to """
                    document.getElementById('ping-btn').addEventListener('click', () => {
                        document.getElementById('status').textContent = 'Executed at ' + new Date().toLocaleTimeString();
                    });
                """.trimIndent(),
            )

            TemplateType.EMPTY_GRADLE -> linkedMapOf(
                "README.md" to "# $projectName\n\nEmpty workspace created in CodeForge IDE.\n",
                ".gitignore" to "build/\n.gradle/\nlocal.properties\n*.apk\n",
            )
        }
    }
}
