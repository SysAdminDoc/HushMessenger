package app.hushmessenger.patches.controls

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

internal const val LOGOUT_ROUTE = "$HOST_SCREENS->logoutRoute()Ljava/lang/String;"
internal const val ACCOUNT_LOGIN_ACTIVITY = "Lcom/facebook/messaging/accountlogin/AccountLoginActivity;"
private const val CONTEXT = "Landroid/content/Context;"
private const val LOGOUT_INTENT = "(${CONTEXT}Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;"
/** 590's builder also takes a third String and a flag, which the launcher passes as null and false. */
private const val LOGOUT_INTENT_590 = "(${CONTEXT}Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)Landroid/content/Intent;"
private const val START_INTENT = "(${CONTEXT}Landroid/content/Intent;)Z"
private const val LOGOUT_SOURCE = "logout_source"
private const val PUT_EXTRA = "Landroid/content/Intent;->putExtra(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;"
private val OBJECT_MOVES = setOf(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16)

private fun Method.code() = implementation?.instructions?.toList().orEmpty()
private fun Method.strings() = code().mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }

/**
 * #88: Messenger's own Log out, the static (Context)V its account switcher calls. It starts AccountLoginActivity's
 * logout flow from the entry point "entry_point_logout" with "ACCOUNT_SWITCHER" as the source, and that screen runs
 * Messenger's real auth_logout. Exact shape only: straight line, those strings in that order, the logout intent
 * built from the method's own Context and started from it. 590's builder takes two more arguments, a String and a
 * flag, and the launcher gives them null and false. Its armv7 builds take an options singleton instead of the
 * source and both extra Strings as nulls, and put the source on the intent as "logout_source" before starting it.
 * Anything else is no route, so settings show the row as unavailable instead of starting something else.
 */
internal fun Method.isLogoutLauncher(): Boolean {
    if (!AccessFlags.STATIC.isSet(accessFlags) || returnType != "V" || parameterTypes.map { it.toString() } != listOf(CONTEXT)) return false
    val code = code()
    val registers = implementation?.registerCount ?: return false
    if (code.isEmpty() || code.last().opcode != Opcode.RETURN_VOID || code.any { it is OffsetInstruction }) return false
    val arm7 = strings() == listOf("entry_point_logout", "ACCOUNT_SWITCHER", LOGOUT_SOURCE)
    if (!arm7 && strings() != listOf("entry_point_logout", "ACCOUNT_SWITCHER")) return false
    fun constant(value: String) = code.single { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == value }
        .let { (it as OneRegisterInstruction).registerA }
    val context = registers - 1
    fun MethodReference.isLogoutBuilder(): Boolean {
        if (definingClass != ACCOUNT_LOGIN_ACTIVITY || returnType != "Landroid/content/Intent;") return false
        val params = parameterTypes.map { it.toString() }
        return if (arm7) params.size == 6 && params[0] == CONTEXT && params[1].startsWith("L") && params[1].endsWith(";") &&
            params.subList(2, 5).all { it == "Ljava/lang/String;" } && params[5] == "Z"
        else "(${params.joinToString("")})Landroid/content/Intent;" in setOf(LOGOUT_INTENT, LOGOUT_INTENT_590)
    }
    val calls = code.withIndex().filter { it.value.opcode == Opcode.INVOKE_STATIC || it.value.opcode == Opcode.INVOKE_STATIC_RANGE }
    val build = calls.filter { ((it.value as ReferenceInstruction).reference as? MethodReference)?.isLogoutBuilder() == true }
    val (at, call) = build.singleOrNull() ?: return false
    // The code runs straight through, so the last write before the call is the value it passes.
    fun lastWrite(register: Int): Int? = (at - 1 downTo 0).firstOrNull { i ->
        val write = code[i] as? OneRegisterInstruction
        code[i].opcode.setsRegister() && write != null &&
            (write.registerA == register || code[i].opcode.setsWideRegister() && write.registerA + 1 == register)
    }
    fun zeroAt(register: Int): Boolean {
        var current = register
        repeat(4) {
            val i = lastWrite(current) ?: return false
            val write = code[i]
            if (write.opcode == Opcode.CONST_4 &&
                (write as NarrowLiteralInstruction).narrowLiteral == 0) return true
            val move = write as? TwoRegisterInstruction
            if (write.opcode !in OBJECT_MOVES || move == null) return false
            current = move.registerB
        }
        return false
    }
    fun startsIntent(at: Int, result: OneRegisterInstruction): Boolean {
        val start = code.getOrNull(at)?.takeIf { it.opcode == Opcode.INVOKE_STATIC } as? FiveRegisterInstruction ?: return false
        val started = (start as ReferenceInstruction).reference as MethodReference
        return "(${started.parameterTypes.joinToString("")})${started.returnType}" == START_INTENT &&
            start.registerCount == 2 && start.registerC == context && start.registerD == result.registerA
    }
    val result = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.MOVE_RESULT_OBJECT } as? OneRegisterInstruction ?: return false
    if (!arm7) {
        val five = call as? FiveRegisterInstruction ?: return false
        if (five.registerCount !in setOf(3, 5) || five.registerC != context || five.registerD != constant("entry_point_logout") ||
            five.registerE != constant("ACCOUNT_SWITCHER")) return false
        if (five.registerCount == 5 && !(zeroAt(five.registerF) && zeroAt(five.registerG))) return false
        return startsIntent(at + 2, result)
    }
    val range = call as? RegisterRangeInstruction ?: return false
    if (range.registerCount != 6) return false
    val args = (range.startRegister until range.startRegister + 6).toList()
    if (args[2] != constant("entry_point_logout")) return false
    val first = lastWrite(args[0])?.let { code[it] }
    if (first?.opcode !in OBJECT_MOVES || (first as TwoRegisterInstruction).registerB != context) return false
    if (code[lastWrite(args[1]) ?: return false].opcode != Opcode.SGET_OBJECT) return false
    if (!zeroAt(args[3]) || !zeroAt(args[4]) || !zeroAt(args[5])) return false
    val source = code.getOrNull(at + 2)?.takeIf {
        ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == LOGOUT_SOURCE
    } as? OneRegisterInstruction ?: return false
    val put = code.getOrNull(at + 3)?.takeIf { it.opcode == Opcode.INVOKE_VIRTUAL } as? FiveRegisterInstruction ?: return false
    if ((put as ReferenceInstruction).reference.toString() != PUT_EXTRA || put.registerCount != 3 ||
        put.registerC != result.registerA || put.registerD != source.registerA ||
        put.registerE != constant("ACCOUNT_SWITCHER")) return false
    return startsIntent(at + 4, result)
}

/** The one logout launcher in [classes], or null when there's none or more than one. */
internal fun findLogoutRoute(classes: Iterable<ClassDef>): String? =
    classes.flatMap { owner -> owner.methods.filter { it.strings().contains("entry_point_logout") && it.isLogoutLauncher() } }
        .singleOrNull()?.hookId()

/** Writes [route] as what HostScreens.logoutRoute returns. Its stock body is one constant string and the return. */
internal fun MutableMethod.writeLogoutRoute(route: String) {
    val instructions = implementation?.instructions?.toList().orEmpty()
    val constant = instructions.getOrNull(0) as? OneRegisterInstruction
    val exit = instructions.getOrNull(1) as? OneRegisterInstruction
    if (hookId() != LOGOUT_ROUTE || !AccessFlags.STATIC.isSet(accessFlags) || instructions.size != 2 ||
        instructions[0].opcode != Opcode.CONST_STRING || instructions[1].opcode != Opcode.RETURN_OBJECT || constant == null ||
        constant.registerA != exit?.registerA || ((instructions[0] as? ReferenceInstruction)?.reference as? StringReference)?.string != "") {
        throw PatchException("Messenger controls: the extension's log out route differs from this patch version")
    }
    replaceInstruction(0, "const-string v${constant.registerA}, \"$route\"")
}

/** Points settings' Log out at Messenger's own, or leaves it empty with a warning so the row says it's unavailable. */
internal fun resolveLogoutRoute(classes: Iterable<ClassDef>, stub: MutableMethod?) {
    stub ?: throw PatchException("Messenger controls: the extension's log out route differs from this patch version")
    val route = findLogoutRoute(classes)
    if (route == null) {
        java.util.logging.Logger.getLogger("").warning(
            "Messenger controls: Messenger's own log out wasn't found in this build, so settings show Log out as unavailable")
        return
    }
    stub.writeLogoutRoute(route)
}
