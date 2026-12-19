package killua.dev.cleaner.data.backend

import killua.dev.cleaner.ipc.IpcConstants
import killua.dev.cleaner.ipc.RuleFileCodec
import killua.dev.cleaner.ipc.RuleParcel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuleFileWriter @Inject constructor(private val shell: RootShell) {

    // Acquire before touching Room so a delayed snapshot cannot overwrite a newer save.
    private val publication = Mutex()

    suspend fun write(save: suspend () -> RuleParcel): Boolean = publication.withLock {
        shell.run(RuleFileScript.write(listOf(save()))).isSuccess
    }

    suspend fun replaceAll(userId: Int, snapshot: suspend () -> List<RuleParcel>): Boolean = publication.withLock {
        shell.run(RuleFileScript.replaceAll(userId, snapshot())).isSuccess
    }
}

internal object RuleFileScript {
    private const val END_MARKER = "__CLEANER_RULE_END__"

    fun write(rules: List<RuleParcel>): String = buildString {
        appendLine("set -e")
        appendLine("umask 077")
        rules.groupBy { it.userId }.forEach { (userId, group) ->
            appendDirectory(userId)
            group.forEach { appendRule(it) }
        }
    }

    fun replaceAll(userId: Int, rules: List<RuleParcel>): String = buildString {
        append(write(rules.filter { it.userId == userId }))
        appendDirectory(userId)
        val keep = rules.filter { it.userId == userId }.map { "${it.packageName}${IpcConstants.RULE_FILE_SUFFIX}" }
        appendLine("for f in '${IpcConstants.RULES_DIR}/$userId/'*${IpcConstants.RULE_FILE_SUFFIX}; do")
        appendLine("  [ -e \"\$f\" ] || continue")
        if (keep.isEmpty()) {
            appendLine("  rm -f \"\$f\"")
        } else {
            appendLine("  case \"\${f##*/}\" in")
            appendLine("    ${keep.joinToString("|") { "'$it'" }}) ;;")
            appendLine("    *) rm -f \"\$f\" ;;")
            appendLine("  esac")
        }
        appendLine("done")
    }

    private fun StringBuilder.appendDirectory(userId: Int) {
        val dir = "${IpcConstants.RULES_DIR}/$userId"
        appendLine("mkdir -p '$dir'")
        appendLine("chmod 700 '${IpcConstants.DATA_DIR}' '${IpcConstants.RULES_DIR}' '$dir'")
    }

    private fun StringBuilder.appendRule(rule: RuleParcel) {
        require(RuleFileCodec.isValidPackageName(rule.packageName)) { "invalid package ${rule.packageName}" }
        val target = IpcConstants.ruleFile(rule.userId, rule.packageName)
        appendAtomicWrite(target, RuleFileCodec.encode(rule), END_MARKER)
    }
}

internal fun StringBuilder.appendAtomicWrite(target: String, content: String, marker: String) {
    appendLine("tmp=\$(mktemp '$target.tmp.XXXXXX')")
    appendLine("trap 'rm -f \"\$tmp\"' EXIT")
    appendLine("cat > \"\$tmp\" <<'$marker'")
    append(content)
    appendLine(marker)
    appendLine("chmod 600 \"\$tmp\"")
    appendLine("mv -f \"\$tmp\" '$target'")
    appendLine("trap - EXIT")
}
