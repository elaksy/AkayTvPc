import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.0"
    id("org.jetbrains.compose") version "1.7.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
}

val buildNo = (System.getenv("AKAY_BUILD") ?: "1").toInt()
// Android deposu (elaksy/AkayTv): derleme akışı "android/" klasörüne indirir
val androidDir = rootDir.resolve(System.getenv("AKAY_ANDROID_DIR") ?: "android")
val androidSrc = androidDir.resolve("app/src/main/java/com/akay/tv")
val androidRes = androidDir.resolve("app/src/main/res")
val genDir = layout.buildDirectory.dir("generated/akay")

/**
 * Windows sürümü Android kaynaklarının KENDİSİNİ derler: ekranlar, listeler, ayarlar, oynatıcı arayüzü tek yerden yönetilir.
 * Burada yalnızca Android'e özel birkaç parça ayıklanır / uyarlanır. Kalıplardan biri artık bulunamazsa derleme
 * sessizce bozulmak yerine açık bir hatayla durur.
 */
val prepareShared by tasks.registering {
    inputs.dir(androidSrc)
    inputs.property("buildNo", buildNo)
    inputs.property("tmdb", System.getenv("TMDB_KEY") ?: "")
    inputs.property("pubkey", System.getenv("UPDATE_PUBKEY") ?: "")
    outputs.dir(genDir)
    doLast {
        val out = genDir.get().asFile
        out.deleteRecursively()
        val pkg = out.resolve("com/akay/tv").apply { mkdirs() }

        fun String.must(old: String, new: String, file: String): String {
            if (!contains(old)) throw GradleException("$file içinde beklenen kalıp yok: $old  (build.gradle.kts güncellenmeli)")
            return replace(old, new)
        }
        fun String.cut(from: String, to: String, file: String): String {
            val a = indexOf(from); val b = indexOf(to)
            if (a < 0 || b <= a) throw GradleException("$file içinde kesilecek bölüm bulunamadı: $from")
            return removeRange(a, b)
        }

        androidSrc.listFiles()!!.filter { it.extension == "kt" && it.name != "MainActivity.kt" }.forEach { f ->
            var s = f.readText().replace("\r\n", "\n")
            // Fareyle yatay listeleri sürükleyebilmek için
            s = s.replace("import androidx.compose.foundation.lazy.LazyRow\n", "")
            s = s.replace(Regex("\\bLazyRow\\("), "MouseLazyRow(")
            s = s.replace(".horizontalScroll(", ".mouseHScroll(")
            if (f.name == "Updater.kt") s = s.must("import androidx.core.content.FileProvider\n", "", f.name).cut("/** Uygulama içi güncelleme", "/** Yayıncının sources.json", f.name)
            if (f.name == "Ui.kt") s = s.cut("@Composable\nfun UpdateDialog()", "// ======================= İLK KULLANIM", f.name)
            if (f.name == "Settings.kt") {
                s = s.must("Oynatıcı: Media3 ExoPlayer 1.4.1 (HLS, MP4, TS, altyazı, Chromecast)", "Oynatıcı: VLC (HLS, DASH, MP4, MKV, TS, altyazı)", f.name)
            }
            if (f.name == "Player.kt") {
                // Pencere yatayken de tam ekrana geçilebilsin
                s = s.must("add(\"⤢ Küçült\" to { exitFull() })", "add((if (com.akay.tv.desktop.Desk.isFullscreen) \"⤢ Küçült\" else \"⛶ Tam ekran\") to { if (com.akay.tv.desktop.Desk.isFullscreen) exitFull() else enterFull() })", f.name)
            }
            // --- Klavye: TV modunda arama kutusu kumandanın OK tuşunu bekler; bilgisayarda doğrudan yazılabilsin ---
            if (f.name == "Browse.kt") {
                s = s.must("val remote = tvMode()", "val remote = false", f.name)
                s = s.must(".combinedClickable(onClick = onClick, onLongClick = onLong)", ".combinedClickable(onClick = onClick, onLongClick = onLong).rightClick { onLong?.invoke() }", f.name)
            }
            if (f.name == "Home.kt") {
                s = s.must("val remote = tvMode()", "val remote = false", f.name)
                s = s.must(".then(if (remote) Modifier.tvFocus(16.dp).clickable { editing = true } else Modifier)", ".then(Modifier.tvFocus(16.dp).clickable { editing = true })", f.name)
            }
            // --- Tam ekran: görünür düğme ve oynatma başlayınca tam ekran (Ayarlar'dan kapatılabilir) ---
            if (f.name == "Player.kt") {
                s = s.must("NeonBtn(\"🔒\") { locked = true; controls = false }", "NeonBtn(\"🔒\") { locked = true; controls = false }\n                                NeonBtn(if (com.akay.tv.desktop.Desk.isFullscreen) \"⤢ Küçült\" else \"⛶ Tam ekran\") { touch++; if (com.akay.tv.desktop.Desk.isFullscreen) exitFull() else enterFull() }", f.name)
                s = s.must("pf.bool(\"autoFs\", false)", "pf.bool(\"autoFs\", true)", f.name).replace("pf.bool(\"autoFs\", false)", "pf.bool(\"autoFs\", true)")
            }
            if (f.name == "Settings.kt") {
                s = s.must("SetSwitch(pf, \"autoFs\", false,", "SetSwitch(pf, \"autoFs\", true,", f.name)
                s = s.must("GhostButton(\"🩺  Tanılama raporunu paylaş\") { Diag.share(ctx) }", "GhostButton(\"🩺  Tanılama raporunu paylaş\") { Diag.share(ctx) }\n                    GhostButton(\"🔎  Hata analizi (F12)\") { com.akay.tv.desktop.Desk.showDiag = true }", f.name)
            }
            if (f.name == "Diag.kt") {
                s = s.must("while (buf.size > 300) buf.removeFirst()", "while (buf.size > 300) buf.removeFirst()\n        com.akay.tv.desktop.Desk.appendLog(buf.last)", f.name)
                s = s.must("appendLine(\"Android ${'$'}{Build.VERSION.RELEASE} (API ${'$'}{Build.VERSION.SDK_INT}) · ${'$'}{Build.MANUFACTURER} ${'$'}{Build.MODEL} · ", "appendLine(\"${'$'}{Build.MANUFACTURER} (${'$'}{Build.VERSION.RELEASE}) · ", f.name)
            }
            pkg.resolve(f.name).writeText(s)
        }

        fun lit(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$") + "\""
        pkg.resolve("BuildConfig.kt").writeText(
            "package com.akay.tv\n\nobject BuildConfig {\n" +
                "    val TMDB_KEY: String = ${lit(System.getenv("TMDB_KEY") ?: "")}\n" +
                "    val UPDATE_PUBKEY: String = ${lit((System.getenv("UPDATE_PUBKEY") ?: "").trim())}\n" +
                "    const val VERSION_CODE: Long = ${buildNo}L\n" +
                "    const val VERSION_NAME: String = \"1.0.$buildNo\"\n}\n"
        )
    }
}

val prepareIcons by tasks.registering(Copy::class) {
    from(androidRes.resolve("mipmap-xxxhdpi")) { include("*.png") }
    from(androidRes.resolve("drawable-nodpi")) { include("ic_pv_*.png") }
    into(layout.buildDirectory.dir("generated/icons/icons"))
}

sourceSets.main {
    kotlin.srcDir(genDir)
    resources.srcDir(layout.buildDirectory.dir("generated/icons"))
}
tasks.named("compileKotlin") { dependsOn(prepareShared) }
tasks.named("processResources") { dependsOn(prepareIcons) }

kotlin {
    jvmToolchain(17)
    compilerOptions {
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        optIn.add("androidx.compose.foundation.ExperimentalFoundationApi")
        optIn.add("androidx.compose.foundation.layout.ExperimentalLayoutApi")
        optIn.add("androidx.compose.ui.ExperimentalComposeUiApi")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("uk.co.caprica:vlcj:4.8.3")
    implementation("net.java.dev.jna:jna-platform:5.14.0")
}

compose.desktop {
    application {
        mainClass = "com.akay.tv.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g")
        nativeDistributions {
            targetFormats(TargetFormat.Exe)
            packageName = "AkayTV"
            packageVersion = "1.0.$buildNo"
            vendor = "Akay"
            description = "AkayTV"
            includeAllModules = true
            windows { iconFile.set(project.file("icon.ico")) }
        }
    }
}
