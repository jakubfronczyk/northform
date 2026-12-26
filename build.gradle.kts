// Root build: declares plugin versions once (from gradle/libs.versions.toml, D15); modules apply them.
plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.sqldelight) apply false
}

// Module edge check: a module may only depend on the project modules listed for it in tools/module-edges.txt.
// Gradle already hides what a build file does not declare; this stops a NEW edge (say :engine -> :persistence) from
// landing without the allow-list changing in the same PR. Main and test source sets are checked separately.
abstract class CheckModuleEdges : DefaultTask() {
    /** project path -> "main=a,b;test=c", read from the configurations at configuration time (config-cache safe). */
    @get:Input abstract val actual: MapProperty<String, String>
    @get:InputFile abstract val allowed: RegularFileProperty

    private val kinds = listOf("main", "test")

    private fun parseList(list: String) = list.split(',').filter { it.isNotBlank() }.toSortedSet()

    /** `main=a,b test=c` -> kind to modules; a token that is not `main=`/`test=` fails loudly, never reads as "no edges". */
    private fun parseKinds(tokens: List<String>, where: String): Map<String, Set<String>> {
        val parsed = tokens.associate { token ->
            val kind = token.substringBefore('=')
            if ('=' !in token || kind !in kinds) throw GradleException("$where: expected ${kinds.joinToString(" ") { "$it=<a,b>" }}, got '$token'")
            kind to parseList(token.substringAfter('='))
        }
        val missing = kinds - parsed.keys
        if (missing.isNotEmpty()) throw GradleException("$where: missing ${missing.joinToString { "$it=" }}")
        return parsed
    }

    @TaskAction
    fun check() {
        val allow = allowed.get().asFile.readLines().withIndex()
            .map { (i, line) -> (i + 1) to line.trim() }
            .filter { (_, line) -> line.isNotEmpty() && !line.startsWith("#") }
            .associate { (n, line) ->
                val parts = line.split(Regex("\\s+"))
                parts[0] to parseKinds(parts.drop(1), "tools/module-edges.txt:$n")
            }
        val problems = mutableListOf<String>()
        val modules = actual.get()
        for (m in modules.keys.sorted()) {
            val have = parseKinds(modules.getValue(m).split(';'), m)
            val want = allow[m]
            if (want == null) { problems += "$m: not listed in tools/module-edges.txt"; continue }
            for (kind in kinds) {
                val extra = have.getValue(kind) - want.getValue(kind)
                if (extra.isNotEmpty()) problems += "$m: $kind depends on ${extra.joinToString()}, not allowed (tools/module-edges.txt)"
            }
        }
        (allow.keys - modules.keys).forEach { problems += "$it: listed in tools/module-edges.txt but not a module" }
        if (problems.isNotEmpty()) throw GradleException("check-module-edges failed:\n" + problems.joinToString("\n") { "  $it" })
        println("check-module-edges: ok (${modules.size} modules)")
    }
}

val checkModuleEdges = tasks.register<CheckModuleEdges>("checkModuleEdges") {
    group = "verification"
    description = "Fails when a module depends on a project module that tools/module-edges.txt does not allow."
    allowed.set(layout.projectDirectory.file("tools/module-edges.txt"))
}

gradle.projectsEvaluated {
    val declared = Regex("^[A-Za-z0-9]+(Api|Implementation|CompileOnly|RuntimeOnly)$")
    checkModuleEdges.configure {
        actual.set(subprojects.associate { p ->
            val edges = p.configurations.filter { declared.matches(it.name) }.flatMap { c ->
                c.dependencies.withType<ProjectDependency>().map { (if ("Test" in c.name) "test" else "main") to it.path.removePrefix(":") }
            }.distinct()
            fun list(kind: String) = edges.filter { it.first == kind }.map { it.second }.sorted().joinToString(",")
            p.path.removePrefix(":") to "main=${list("main")};test=${list("test")}"
        })
    }
}
