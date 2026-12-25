/* SPDX-License-Identifier: GPL-3.0-only */
package app.hushmessenger.patches.controls

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.hushmessenger.patches.MessengerTarget
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import java.util.logging.Logger
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.packageMetadata
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val SHARE = "Lapp/hushmessenger/extension/PinnedShareCompletion;"
private const val ORDER = "Lapp/hushmessenger/extension/InboxPinnedOrder;"
private const val LIST = "Lcom/google/common/collect/ImmutableList;"
private const val RECENTS = "Lcom/facebook/messaging/sharing/broadcastflow/mutation/loader/plugins/sections/recentssectionloader/BroadcastFlowRecentsSectionLoader;"
private const val MSYS = "Lcom/facebook/messaging/msys/threadlist/plugins/core/itemsupplier/ThreadListItemSupplierImplementation;"
private const val MODULAR = "Lcom/facebook/messaging/modularsync/plugins/inbox/itemsupplier/ModularSyncThreadListItemSupplierImplementation;"
private const val PUBLISH = "LX/RJb;"
private val pinOrderTarget = MessengerTarget.compatibility(mapOf("591.1.0.72.94" to listOf(348119518)))
private var completionRequested = false
private var inboxOrderRequested = false

private fun fail(detail: String): Nothing = throw PatchException("Pinned chat ordering: $detail")
private data class Site(val method: MutableMethod, val at: Int, val code: List<String>)

/** Find the exact raw list read, after Hush's arrange() (if present). Never touch pin/unpin or the story loader. */
private fun inboxSite(method: MutableMethod, modular: Boolean): Site {
    val impl = method.implementation ?: fail("missing inbox implementation")
    val ins = impl.instructions
    fun ref(i: Int) = (ins.getOrNull(i) as? ReferenceInstruction)?.reference?.toString()
    val field = if (modular) "LX/3le;->A00:$LIST" else "$MSYS->A04:$LIST"
    val register = if (modular) 7 else 2
    val receiver = if (modular) 6 else 3
    val fieldAt = ins.indices.filter { i ->
        val f = ins[i] as? TwoRegisterInstruction
        ins[i].opcode == Opcode.IGET_OBJECT && ref(i) == field && f != null && f.registerA == register && f.registerB == receiver &&
            if (modular) ref(i+1) == "Ljava/util/AbstractCollection;->isEmpty()Z" &&
                (ins[i+1] as? FiveRegisterInstruction)?.registerC == register
            else ins.getOrNull(i+1)?.opcode == Opcode.CONST_4 &&
                ref(i+2) == "LX/Vla;->A17(Ljava/lang/Object;I)V" &&
                (ins[i+2] as? FiveRegisterInstruction)?.registerC == register
    }.singleOrNull() ?: fail("inbox list read changed (${method.definingClass})")
    if (impl.registerCount != (if (modular) 15 else 32)) fail("inbox registers changed")
    return Site(method, fieldAt + if (modular) 1 else 2,
        listOf("invoke-static/range {v$register .. v$register}, $SHARE->observe(Ljava/lang/Object;)V"))
}

/** Sort the already built UI list, not the source list or the snapshot used by sharing. */
private fun inboxOrderSite(method: MutableMethod, modular: Boolean): Site {
    val impl = method.implementation ?: fail("missing inbox output implementation")
    val ins = impl.instructions
    fun ref(i: Int) = (ins.getOrNull(i) as? ReferenceInstruction)?.reference?.toString()
    val reg = if (modular) 4 else 1
    val at = ins.indices.singleOrNull { ins[it].opcode == Opcode.RETURN_OBJECT }
        ?: fail("inbox output return not unique")
    val exit = ins[at] as? OneRegisterInstruction ?: fail("inbox return changed")
    val previous = if (modular) "Lcom/facebook/xapp/messaging/pre/tracer/PRETracerKt;->A03(Lcom/facebook/xapp/messaging/pre/event/PRELoggingEvent;LX/PRb;)V" else "LX/0Ci;->A00(I)V"
    if (impl.registerCount != (if (modular) 15 else 32) || exit.registerA != reg ||
        ins.getOrNull(at-1)?.opcode != Opcode.INVOKE_STATIC || ref(at-1) != previous)
        fail("inbox output anchor changed (${method.definingClass})")
    return Site(method, at, listOf(
        "invoke-static/range {v$reg .. v$reg}, $ORDER->sort(Ljava/lang/Object;)Ljava/lang/Object;",
        "move-result-object v$reg", "check-cast v$reg, $LIST"))
}

/** Exact 348119518 native mapper/filter contract. No diagnostic probes are needed in Hush. */
private fun recentsSites(loader: MutableMethod): List<Site> {
    val impl = loader.implementation ?: fail("recents implementation missing")
    val ins = impl.instructions
    fun ref(i: Int) = (ins.getOrNull(i) as? ReferenceInstruction)?.reference?.toString()
    val filter = ins.indices.singleOrNull { ref(it) == "LX/RVV;->A00(Lcom/facebook/auth/usersession/FbUserSession;${LIST}Ljava/util/Set;Ljava/util/Set;I)$LIST" }
        ?: fail("recents filter not unique")
    val merge = filter - 3
    val call = ins[filter] as? FiveRegisterInstruction
    if (impl.registerCount != 24 || ref(merge) != "Ljava/util/AbstractCollection;->isEmpty()Z" ||
        (ins[merge] as? FiveRegisterInstruction)?.registerC != 9 ||
        ins[filter].opcode != Opcode.INVOKE_STATIC ||
        call == null || call.registerCount != 5 || call.registerC != 3 || call.registerD != 9 ||
        call.registerE != 11 || call.registerF != 10 || call.registerG != 12 ||
        ins.getOrNull(filter+1)?.opcode != Opcode.MOVE_RESULT_OBJECT ||
        (ins[filter+1] as? OneRegisterInstruction)?.registerA != 9)
        fail("recents filter register/anchor mismatch")
    val ctor = ins.indices.singleOrNull { ref(it) == "LX/SJ6;-><init>(Lcom/facebook/messaging/model/threadkey/ThreadKey;LX/Rf2;Lcom/google/common/util/concurrent/SettableFuture;Ljava/lang/String;IZZZZ)V" }
        ?: fail("stock recents runnable missing")
    val range = ins[ctor] as? RegisterRangeInstruction
    fun move(i: Int, opcode: Opcode, dest: Int, source: Int): Boolean {
        val instruction = ins.getOrNull(i) as? TwoRegisterInstruction ?: return false
        return instruction.opcode == opcode && instruction.registerA == dest && instruction.registerB == source
    }
    if (ins[ctor].opcode != Opcode.INVOKE_DIRECT_RANGE || range == null || range.startRegister != 13 || range.registerCount != 10 ||
        merge != ctor+16 || ref(ctor-9) != "LX/5N7;->A0h()Lcom/google/common/util/concurrent/SettableFuture;" ||
        ins[ctor-8].opcode != Opcode.MOVE_RESULT_OBJECT || (ins[ctor-8] as? OneRegisterInstruction)?.registerA != 16 ||
        !move(ctor-3, Opcode.MOVE_FROM16, 20, 12) || !move(ctor-2, Opcode.MOVE_FROM16, 22, 21) ||
        !move(ctor-1, Opcode.MOVE_OBJECT_FROM16, 17, 0) ||
        ins.subList(ctor+1, merge).map { it.opcode } != listOf(Opcode.INVOKE_INTERFACE, Opcode.IGET_OBJECT,
            Opcode.INVOKE_VIRTUAL_RANGE, Opcode.MOVE_RESULT_OBJECT, Opcode.CHECK_CAST, Opcode.CONST_4,
            Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL,
            Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT) ||
        (ins[merge-1] as? OneRegisterInstruction)?.registerA != 9)
        fail("recents mapper flow mismatch")
    return listOf(
        Site(loader, filter, listOf("invoke-static {v3, v9, v12}, $SHARE->displayLimit(Ljava/lang/Object;Ljava/lang/Object;I)I",
            "move-result v12")),
        Site(loader, merge, listOf("move-object/from16 v14, v9",
            "invoke-static/range {v14 .. v20}, $SHARE->complete(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;IZZ)Ljava/lang/Object;",
            "move-result-object v9", "check-cast v9, $LIST")))
}

private fun publishSite(method: MutableMethod): Site {
    val impl = method.implementation ?: fail("missing publisher implementation")
    val ins = impl.instructions
    fun ref(i: Int) = (ins.getOrNull(i) as? ReferenceInstruction)?.reference?.toString()
    val at = ins.indices.singleOrNull { ref(it) == "LX/RFo;->A0H:$LIST" && ins[it].opcode == Opcode.IPUT_OBJECT }
        ?: fail("publisher state store not unique")
    val store = ins[at] as? TwoRegisterInstruction ?: fail("publisher state store changed")
    if (impl.registerCount != 6 || store.registerA != 5 || store.registerB != 2 ||
        ref(at-2) != "LX/SaG;->CbZ()LX/RFo;" || ins[at-1].opcode != Opcode.MOVE_RESULT_OBJECT ||
        (ins[at-1] as? OneRegisterInstruction)?.registerA != 2)
        fail("publisher registers/entry changed")
    return Site(method, at, listOf(
        "invoke-static {v2, v5}, $SHARE->filterSections(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
        "move-result-object v5", "check-cast v5, $LIST"))
}

/** Only an explicitly supported stock variant. No default selection on unverified variants. */
internal val pinOrderCore = patch(description = "Install shared pinned chat ordering hooks") {
    dependsOn(settingsExtension)
    execute {
        completionRequested = false
        inboxOrderRequested = false
        if (packageMetadata.versionCode.toString() != "348119518")
            fail("only stock Messenger 591.1.0.72.94 / 348119518 has been checked")
    }
    finalize {
        val complete = completionRequested
        val order = inboxOrderRequested
        completionRequested = false
        inboxOrderRequested = false
        val msys = mutableClassDefBy(MSYS).methods.single { it.name == "A0I" && it.parameterTypes.isEmpty() && it.returnType == LIST }
        val modular = mutableClassDefBy(MODULAR).methods.single { it.name == "A05" && it.parameterTypes.isEmpty() && it.returnType == LIST }
        val sites = mutableListOf<Site>()
        if (complete) {
            val recents = mutableClassDefBy(RECENTS).methods.single { it.name == "A00" && it.parameterTypes.isEmpty() && it.returnType == "V" }
            val publish = mutableClassDefBy(PUBLISH).methods.single { it.name == "A00" && it.parameterTypes.map { p -> p.toString() } == listOf(LIST) && it.returnType == "V" }
            sites.addAll(listOf(inboxSite(msys, false), inboxSite(modular, true), publishSite(publish)) + recentsSites(recents))
        }
        if (order) sites.addAll(listOf(inboxOrderSite(msys, false), inboxOrderSite(modular, true)))
        for (site in sites.sortedByDescending { it.at }) {
            site.code.forEachIndexed { i, code -> site.method.addInstruction(site.at + i, code) }
        }
        Logger.getLogger("").info("Pinned chat ordering: share=$complete, inbox=$order")
    }
}

internal fun pinOrderControl(key: String, title: String, description: String) = patch(
    name = title,
    description = "$description Select in Expert mode. Starts off. Turn it on in HushMessenger settings > Controls.",
    default = false,
) {
    category(if (key == "sort_pinned_inbox") "Inbox" else "Chat menu")
    compatibleWith(pinOrderTarget)
    dependsOn(settingsExtension, pinOrderCore)
    execute {
        when (key) {
            "pinned_recent_share" -> completionRequested = true
            "sort_pinned_inbox" -> inboxOrderRequested = true
            else -> fail("unknown pinned chat control")
        }
        document("AndroidManifest.xml").use { it.addFeature(key) }
        recordControl(key)
    }
}
