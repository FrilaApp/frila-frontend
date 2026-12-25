// Raiz do projeto Android do Frila. Nenhum plugin é aplicado aqui diretamente;
// cada módulo declara seus próprios plugins (ver android/core/dominio/build.gradle.kts).
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.firebase.crashlytics.plugin) apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

subprojects {
    // O formato padrão da CI mostra só a classe e a linha da falha. Com mensagem, pilha completa e causas, uma falha que não
    // reproduz localmente (corrida de tempo) deixa de exigir um PR de laboratório para ser diagnosticada. Só falhas: sem stdout.
    tasks.withType<Test>().configureEach {
        testLogging {
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            showCauses = true
            showStackTraces = true
        }
    }
    // API que não existe no minSdk (28) só estoura no aparelho, com NoSuchMethodError: os testes rodam na JVM do computador
    // e no Robolectric. O `bundleRelease` e o `assembleRelease` da CI já rodam o `lintVital`, que só olha o que é fatal:
    // `NewApi` passa a ser, em cada módulo (cada um analisa o próprio código com a própria configuração).
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> { lint { fatal += "NewApi" } }
    }
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            lint {
                fatal += "NewApi"
                checkDependencies = true
            }
        }
    }
    plugins.withId("org.jetbrains.kotlin.jvm") {
        // O lint não confere API de Android em módulo JVM puro. O código de produção deles compila contra a API do Java 8
        // (a que o Android 9 tem em `java.*`): um `Duration.toMinutesPart()` (Java 9) vira erro de compilação. Os testes
        // seguem no JDK 17.
        tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
                freeCompilerArgs.add("-Xjdk-release=1.8")
            }
        }
        tasks.named<JavaCompile>("compileJava") { options.release.set(8) }
        tasks.register("testDebugUnitTest") {
            group = "verification"
            description = "Alias para execução de testes unitários na CI"
            dependsOn("test")
        }
        tasks.register("assembleDebug") {
            group = "build"
            description = "Alias para compilação em módulos Kotlin JVM puros na CI"
            dependsOn("assemble")
        }
    }
}
