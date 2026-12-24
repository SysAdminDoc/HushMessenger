package compat;

import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;

import java.io.*;
import java.nio.file.*;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.*;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import static compat.CompatReport.*;
import static compat.Bubbles.*;
import static compat.Coexist.*;
import static compat.Media.*;
import static compat.Inbox.*;
import static compat.MessageLog.*;
import static compat.Tabs.*;
import static compat.Menus.*;
import static compat.Chats.*;
import static compat.Looks.*;
import static compat.TopBar.*;
import static compat.Controls.*;
import static compat.Drawer.*;

/** Quiet calls, Android Auto, local search, call recording, the home header and the phone id. */
final class Extras {

    static final String RTC_NOTIFICATION_SERVICE ="Lcom/facebook/rtc/notification/RtcNotificationForegroundService;";

    /**
     * The flag register of the log entry built right after a name: a static (Object, boolean) call that takes the
     * name's register first and the flag second, in either invoke form, or -1.
     */
    static int namedFlag(Instruction i, int name) {
        if (i.getOpcode() != Opcode.INVOKE_STATIC && i.getOpcode() != Opcode.INVOKE_STATIC_RANGE) return -1;
        if (!(i instanceof ReferenceInstruction ri) || !(ri.getReference() instanceof MethodReference target)) return -1;
        if (!List.of("Ljava/lang/Object;", "Z").equals(target.getParameterTypes().stream().map(Object::toString).toList())) return -1;
        if (i instanceof FiveRegisterInstruction call && call.getRegisterCount() == 2 && call.getRegisterC() == name) return call.getRegisterD();
        if (i instanceof RegisterRangeInstruction range && range.getRegisterCount() == 2 && range.getStartRegister() == name) return name + 1;
        return -1;
    }

    /**
     * The flag logged under the name at logged: the entry right after the name takes it directly, or the 32-bit
     * builds' copy of it made just before the entry, or -1.
     */
    static int loggedFlag(List<Instruction> code, int logged) {
        if (!(code.get(logged) instanceof OneRegisterInstruction named) || logged + 1 >= code.size()) return -1;
        int name = named.getRegisterA();
        var next = code.get(logged + 1);
        int text = textFlag(code, logged, name);
        if (text >= 0) return text;
        if (!Set.of(Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16).contains(next.getOpcode())) return namedFlag(next, name);
        var copy = (TwoRegisterInstruction) next;
        if (copy.getRegisterA() == name || logged + 2 >= code.size()) return -1;
        return namedFlag(code.get(logged + 2), name) == copy.getRegisterA() ? copy.getRegisterB() : -1;
    }

    /**
     * 587's log entry: the flag turned into its String right after the name, that String's result, then a pair made from
     * the name and the String. The flag register, or -1. Mirrors QuietCalls.kt's textFlag.
     */
    static int textFlag(List<Instruction> code, int logged, int name) {
        if (logged + 4 >= code.size() || !"Ljava/lang/String;->valueOf(Z)Ljava/lang/String;".equals(ref(code.get(logged + 1)))) return -1;
        var text = code.get(logged + 1);
        int flag;
        if (text instanceof FiveRegisterInstruction call && call.getRegisterCount() == 1) flag = call.getRegisterC();
        else if (text instanceof RegisterRangeInstruction range && range.getRegisterCount() == 1) flag = range.getStartRegister();
        else return -1;
        if (code.get(logged + 2).getOpcode() != Opcode.MOVE_RESULT_OBJECT || code.get(logged + 3).getOpcode() != Opcode.NEW_INSTANCE) return -1;
        int result = register(code.get(logged + 2)), pair = register(code.get(logged + 3));
        // 591 copies the new pair into a low register before it calls the pair's constructor.
        var copy = code.get(logged + 4);
        boolean copied = Set.of(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16).contains(copy.getOpcode()) &&
            ((TwoRegisterInstruction) copy).getRegisterB() == pair;
        if (copied) {
            if (logged + 5 >= code.size()) return -1;
            pair = register(copy);
        }
        var made = code.get(logged + (copied ? 5 : 4));
        if (made.getOpcode() != Opcode.INVOKE_DIRECT || !(ref(code.get(logged + 3)) + "-><init>(Ljava/lang/Object;Ljava/lang/Object;)V").equals(ref(made))) return -1;
        var args = (FiveRegisterInstruction) made;
        return args.getRegisterCount() == 3 && args.getRegisterC() == pair && args.getRegisterD() == name && args.getRegisterE() == result ? flag : -1;
    }

    /** Index of the one const-string with this text, or -1 when there are none or several. */
    static int onlyString(List<Instruction> code, String text) {
        int at = -1;
        for (int i = 0; i < code.size(); i++) {
            if (code.get(i) instanceof ReferenceInstruction ri && ri.getReference() instanceof StringReference sr && text.equals(sr.getString())) {
                if (at >= 0) return -1;
                at = i;
            }
        }
        return at;
    }

    /**
     * quiet_call_ring: the app's only method naming "Maybe start ringing", an instance run()V that also names
     * ringtone_disabled and notifications_blocked once each. The flag the log entry pairs with ringtone_disabled has
     * exactly one if-nez before "Maybe start ringing" that lands after it and at or before that log (589, whose log comes
     * first: before both, landing forward at or before the log), and nothing jumps
     * to the instruction after that branch. Ahead of that branch sits the call's one chat lookup, an invoke-static/range
     * (ThreadKey, ?, ImmutableList, String, long, boolean)V nothing jumps to. Mirrors QuietCalls.kt.
     */
    static List<Method> quietCallRing(List<ClassDef> classes) {
        var deciders = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (literals(method).contains("Maybe start ringing")) deciders.add(method);
        if (deciders.size() != 1) return List.of();
        var decider = deciders.get(0);
        if (AccessFlags.STATIC.isSet(decider.getAccessFlags()) || !"run".equals(decider.getName()) ||
            !decider.getParameterTypes().isEmpty() || !"V".equals(decider.getReturnType())) return List.of();
        var code = instructions(decider);
        int ring = onlyString(code, "Maybe start ringing"), logged = onlyString(code, "ringtone_disabled");
        if (ring < 0 || logged < 0 || onlyString(code, "notifications_blocked") < 0) return List.of();
        int flag = loggedFlag(code, logged);
        if (flag < 0) return List.of();
        var branches = new ArrayList<Integer>();
        // Up to 588 the skip block (and its log) sits past the ringing; 589 puts it ahead, so the branch only goes forward.
        for (int i = 0; i < Math.min(ring, logged); i++) {
            if (code.get(i).getOpcode() != Opcode.IF_NEZ || register(code.get(i)) != flag) continue;
            int target = mediaTarget(code, i);
            if (target > i && target <= logged && (ring > logged || target > ring)) branches.add(i);
        }
        if (branches.size() != 1 || mediaTargets(decider).contains(branches.get(0) + 1)) return List.of();
        var lookups = new ArrayList<Integer>();
        for (int i = 0; i < code.size(); i++) if (isCallChatLookup(code.get(i))) lookups.add(i);
        if (lookups.size() != 1 || lookups.get(0) > branches.get(0) || mediaTargets(decider).contains(lookups.get(0))) return List.of();
        return List.of(decider);
    }

    static boolean isCallChatLookup(Instruction i) {
        if (i.getOpcode() != Opcode.INVOKE_STATIC_RANGE || !(i instanceof ReferenceInstruction ri) ||
            !(ri.getReference() instanceof MethodReference target) || !"V".equals(target.getReturnType())) return false;
        var types = new ArrayList<String>();
        for (var t : target.getParameterTypes()) types.add(t.toString());
        return types.size() == 6 && "Lcom/facebook/messaging/model/threadkey/ThreadKey;".equals(types.get(0)) &&
            "Lcom/google/common/collect/ImmutableList;".equals(types.get(2)) && "Ljava/lang/String;".equals(types.get(3)) &&
            "J".equals(types.get(4)) && "Z".equals(types.get(5));
    }

    /**
     * quiet_call_notification: the call service's only static (Notification, Context, ...)V method that also takes the
     * service and makes an invoke-virtual startForeground(int, Notification...) call, when nothing jumps to its first
     * instruction. Mirrors QuietCalls.kt.
     */
    static List<Method> quietCallNotification(List<ClassDef> classes) {
        var posters = new ArrayList<Method>();
        for (var cls : classes) {
            if (!RTC_NOTIFICATION_SERVICE.equals(cls.getType())) continue;
            for (var method : cls.getMethods()) {
                var types = params(method);
                if (method.getImplementation() == null || !AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"V".equals(method.getReturnType()) ||
                    types.size() < 3 || !"Landroid/app/Notification;".equals(types.get(0)) || !"Landroid/content/Context;".equals(types.get(1)) ||
                    !types.contains(RTC_NOTIFICATION_SERVICE)) continue;
                for (var i : instructions(method)) {
                    if (i.getOpcode() == Opcode.INVOKE_VIRTUAL && i instanceof ReferenceInstruction ri && ri.getReference() instanceof MethodReference target &&
                        "startForeground".equals(target.getName()) && target.getParameterTypes().size() >= 2 &&
                        "I".contentEquals(target.getParameterTypes().get(0)) && "Landroid/app/Notification;".contentEquals(target.getParameterTypes().get(1))) {
                        posters.add(method);
                        break;
                    }
                }
            }
        }
        if (posters.size() != 1 || mediaTargets(posters.get(0)).contains(0)) return List.of();
        return posters;
    }

    /**
     * quiet_mode: the app's only (Notification, FbUserSession, MessagingNotification, String, int)Z method that also
     * reaches the compat notify, a (String, int, Notification)V call, which is what makes it the messaging
     * notification poster rather than the wrapper that delegates to it. Mirrors QuietMode.kt.
     */
    static List<Method> quietModeNotify(List<ClassDef> classes) {
        var poster = List.of("Landroid/app/Notification;", "Lcom/facebook/auth/usersession/FbUserSession;",
            "Lcom/facebook/messaging/notify/type/MessagingNotification;", "Ljava/lang/String;", "I");
        var compatNotify = List.of("Ljava/lang/String;", "I", "Landroid/app/Notification;");
        var posters = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (method.getImplementation() == null || !"Z".equals(method.getReturnType()) || !params(method).equals(poster)) continue;
            for (var i : instructions(method)) {
                if (i instanceof ReferenceInstruction ri && ri.getReference() instanceof MethodReference target &&
                    "V".equals(target.getReturnType())) {
                    var types = new ArrayList<String>();
                    for (var t : target.getParameterTypes()) types.add(t.toString());
                    if (types.equals(compatNotify)) {
                        posters.add(method);
                        break;
                    }
                }
            }
        }
        if (posters.size() != 1 || mediaTargets(posters.get(0)).contains(0)) return List.of();
        return posters;
    }

    static final String CAR_EXTENSIONS = "android.car.EXTENSIONS";
    static final String CAR_CONVERSATION = "car_conversation";
    static final String PUT_BUNDLE = "Landroid/os/Bundle;->putBundle(Ljava/lang/String;Landroid/os/Bundle;)V";

    /** The car bundle's register when code[index] stores it under android.car.EXTENSIONS loaded right before, else -1. */
    static int carBundleStored(List<Instruction> code, int index) {
        if (!(code.get(index) instanceof FiveRegisterInstruction put) || put.getOpcode() != Opcode.INVOKE_VIRTUAL || put.getRegisterCount() != 3 ||
            !PUT_BUNDLE.equals(ref(put)) || index == 0) return -1;
        var key = code.get(index - 1);
        return CAR_EXTENSIONS.equals(text(key)) && register(key) == put.getRegisterD() ? put.getRegisterE() : -1;
    }

    /**
     * car_messages: the app's only method writing both car_conversation and android.car.EXTENSIONS, an instance (X)V
     * method whose single car bundle store comes right before a return-void nothing jumps to. Mirrors CarMessages.kt.
     */
    static List<Method> carMessages(List<ClassDef> classes) {
        var writers = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            var strings = new HashSet<String>();
            for (var i : instructions(method)) { var s = text(i); if (s != null) strings.add(s); }
            if (strings.contains(CAR_CONVERSATION) && strings.contains(CAR_EXTENSIONS)) writers.add(method);
        }
        if (writers.size() != 1) return List.of();
        var method = writers.get(0);
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"V".equals(method.getReturnType()) || params(method).size() != 1) return List.of();
        var code = instructions(method);
        if (code.stream().filter(i -> CAR_CONVERSATION.equals(text(i))).count() != 1) return List.of();
        var stores = new ArrayList<Integer>();
        for (int i = 0; i < code.size(); i++) if (carBundleStored(code, i) >= 0) stores.add(i);
        if (stores.size() != 1) return List.of();
        int ret = stores.get(0) + 1;
        if (ret >= code.size() || code.get(ret).getOpcode() != Opcode.RETURN_VOID || mediaTargets(method).contains(ret)) return List.of();
        return List.of(method);
    }

    static final long CAR_EXTENSION_FLAG = 0x0081026700011820L;
    static final String CAR_EXTENSION_STEP = "add_android_auto_extension";

    /**
     * car_extension_gate: the app's only method logging add_android_auto_extension, where the flag's one const-wide, a
     * static (Object, long)Z helper or a check-cast and an invoke-interface (J)Z MobileConfig getter, move-result and an
     * if-eqz forward on that result come ahead of the step (591 asks for a car in between), and nothing jumps to the
     * branch. Mirrors carExtensionGate in CarMessages.kt.
     */
    static List<Method> carExtensionGate(List<ClassDef> classes) {
        var steps = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            for (var i : instructions(method)) if (CAR_EXTENSION_STEP.equals(text(i))) { steps.add(method); break; }
        }
        if (steps.size() != 1) return List.of();
        var method = steps.get(0);
        var code = instructions(method);
        var at = new ArrayList<Integer>();
        var ids = new ArrayList<Integer>();
        for (int i = 0; i < code.size(); i++) {
            if (CAR_EXTENSION_STEP.equals(text(code.get(i)))) at.add(i);
            if (code.get(i).getOpcode() == Opcode.CONST_WIDE && ((WideLiteralInstruction) code.get(i)).getWideLiteral() == CAR_EXTENSION_FLAG) ids.add(i);
        }
        if (at.size() != 1 || ids.size() != 1) return List.of();
        int step = at.get(0), id = ids.get(0);
        // 587 reads the flag through a static (Object, long)Z helper right after the id; 586 cast the config and called its getter.
        boolean config = id + 1 < code.size() && code.get(id + 1).getOpcode() == Opcode.CHECK_CAST;
        int readAt = config ? id + 2 : id + 1;
        if (readAt + 2 >= code.size()) return List.of();
        var read = code.get(readAt); var result = code.get(readAt + 1); var branch = code.get(readAt + 2);
        if (branch.getOpcode() != Opcode.IF_EQZ || result.getOpcode() != Opcode.MOVE_RESULT || register(branch) != register(result)) return List.of();
        if (!(read instanceof FiveRegisterInstruction call) || call.getRegisterCount() != 3 ||
            !(((ReferenceInstruction) read).getReference() instanceof MethodReference getter) || !"Z".equals(getter.getReturnType())) return List.of();
        boolean form = config
            ? read.getOpcode() == Opcode.INVOKE_INTERFACE && "Lcom/facebook/mobileconfig/factory/MobileConfigUnsafeContext;".equals(getter.getDefiningClass()) && refParams(getter).equals(List.of("J"))
            : read.getOpcode() == Opcode.INVOKE_STATIC && refParams(getter).equals(List.of("Ljava/lang/Object;", "J"));
        if (!form || register(code.get(id)) != call.getRegisterD()) return List.of();
        int gate = readAt + 2;
        if (step <= gate || mediaTarget(code, gate) <= gate || mediaTargets(method).contains(gate) || register(result) > 0xff) return List.of();
        return List.of(method);
    }

    static final String LOCAL_SEARCH_LIST = "message_search_thread_message_list_fragment";
    static final String LOCAL_THREAD_SUMMARY = "Lcom/facebook/messaging/model/threads/ThreadSummary;";
    static final String LOCAL_THREAD_KEY = "Lcom/facebook/messaging/model/threadkey/ThreadKey;";

    static String localSearchMade(List<Instruction> code, int at) {
        if (at < 0 || at >= code.size() || code.get(at).getOpcode() != Opcode.NEW_INSTANCE) return null;
        return code.get(at) instanceof ReferenceInstruction ri && ri.getReference() instanceof TypeReference type ? type.getType() : null;
    }

    /** The list the picker makes for a chat that isn't encrypted, or null. Mirrors localSearchListType in LocalChatSearch.kt. */
    static String localSearchListType(Method method) {
        if (!"V".equals(method.getReturnType()) || !params(method).equals(List.of(LOCAL_THREAD_SUMMARY, "Ljava/lang/String;", "I"))) return null;
        var code = instructions(method);
        if (code.stream().noneMatch(i -> LOCAL_SEARCH_LIST.equals(text(i)))) return null;
        var lists = new ArrayList<String>();
        for (int i = 0; i + 3 < code.size(); i++) {
            if (code.get(i).getOpcode() != Opcode.INVOKE_VIRTUAL || !(code.get(i) instanceof ReferenceInstruction ri)
                || !(ri.getReference() instanceof MethodReference call) || !LOCAL_THREAD_KEY.equals(call.getDefiningClass())
                || !"Z".equals(call.getReturnType()) || !call.getParameterTypes().isEmpty()
                || code.get(i + 1).getOpcode() != Opcode.MOVE_RESULT || code.get(i + 2).getOpcode() != Opcode.IF_EQZ) continue;
            String encrypted = localSearchMade(code, i + 3), plain = localSearchMade(code, mediaTarget(code, i + 2));
            if (encrypted != null && plain != null && !plain.equals(encrypted)) lists.add(plain);
        }
        return lists.size() == 1 ? lists.get(0) : null;
    }

    /** The list's search method reading the chat's key off the summary once, with the words untouched by then. */
    static boolean isLocalSearchMethod(Method method) {
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"V".equals(method.getReturnType())
            || !params(method).equals(List.of(LOCAL_THREAD_SUMMARY, "Ljava/lang/String;"))) return false;
        var code = instructions(method);
        int summary = parameterRegister(method, 1), words = parameterRegister(method, 2), read = -1;
        for (int i = 0; i < code.size(); i++) {
            if (code.get(i).getOpcode() == Opcode.IGET_OBJECT && code.get(i) instanceof ReferenceInstruction ri
                && ri.getReference() instanceof FieldReference field && LOCAL_THREAD_SUMMARY.equals(field.getDefiningClass())
                && LOCAL_THREAD_KEY.equals(field.getType()) && ((TwoRegisterInstruction) code.get(i)).getRegisterB() == summary) {
                if (read >= 0) return false;
                read = i;
            }
        }
        if (read < 0 || ((TwoRegisterInstruction) code.get(read)).getRegisterA() > 15 || words > 15 || mediaTargets(method).contains(read + 1)) return false;
        for (int i = 0; i < read; i++)
            if (writes(code.get(i), words)) return false;
        return true;
    }

    /** local_chat_search: one picker naming one list with one search method and one view. Mirrors LocalChatSearch.kt. */
    static List<Method> localChatSearch(List<ClassDef> classes) {
        var types = new ArrayList<String>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            String type = localSearchListType(method);
            if (type != null) types.add(type);
        }
        if (types.size() != 1) return List.of();
        var search = new ArrayList<Method>();
        var view = new ArrayList<Method>();
        for (var cls : classes) {
            if (!types.get(0).equals(cls.getType())) continue;
            for (var method : cls.getMethods()) {
                if (isLocalSearchMethod(method)) search.add(method);
                if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) && "onViewCreated".equals(method.getName()) && "V".equals(method.getReturnType())
                    && params(method).equals(List.of("Landroid/view/View;", "Landroid/os/Bundle;")) && method.getImplementation() != null) view.add(method);
            }
        }
        return search.size() == 1 && view.size() == 1 ? List.of(search.get(0), view.get(0)) : List.of();
    }

    static final String UNREAD_SNIPPET_CLASS =
        "Lcom/facebook/messaging/threadlist/plugins/core/threadsnippet/unreadcount/UnreadCountSnippetImpl;";
    static final String LONG_MAXIMUM = "Ljava/lang/Math;->max(JJ)J";

    /** The chat-list unread answer: three long comparisons, a maximum, and five of the summary's own times. */
    static boolean isUnreadAnswer(Method method) {
        if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"Z".equals(method.getReturnType())
            || !params(method).equals(List.of(LOCAL_THREAD_SUMMARY))) return false;
        var code = instructions(method);
        int comparisons = 0, keyReads = 0;
        boolean maximum = false;
        var times = new LinkedHashSet<String>();
        for (var instruction : code) {
            if (instruction.getOpcode() == Opcode.CMP_LONG) comparisons++;
            if (LONG_MAXIMUM.equals(calledName(instruction))) maximum = true;
            if (instruction.getOpcode() == Opcode.IGET_WIDE && instruction instanceof ReferenceInstruction ri
                && ri.getReference() instanceof FieldReference field
                && LOCAL_THREAD_SUMMARY.equals(field.getDefiningClass()) && "J".equals(field.getType()))
                times.add(field.getName());
            // 591 also compares the chat key's own id for one kind of chat.
            if (instruction.getOpcode() == Opcode.IGET_WIDE && instruction instanceof ReferenceInstruction ri
                && ri.getReference() instanceof FieldReference field && LOCAL_THREAD_KEY.equals(field.getDefiningClass())) keyReads++;
        }
        return comparisons == 3 + keyReads && maximum && times.size() == 5;
    }

    /**
     * local_read: the one unread answer the chat list shares, read out of the unread-count snippet whose own plugin
     * name survives every build, then confirmed by the answer's shape. Mirrors LocalRead.kt.
     */
    static List<Method> localRead(List<ClassDef> classes) {
        var asked = new LinkedHashSet<String>();
        for (var cls : classes) {
            if (!UNREAD_SNIPPET_CLASS.equals(cls.getType())) continue;
            for (var method : cls.getMethods()) {
                if (!params(method).equals(List.of(LOCAL_THREAD_SUMMARY))) continue;
                for (var instruction : instructions(method)) {
                    if (instruction.getOpcode() != Opcode.INVOKE_STATIC
                        || !(instruction instanceof ReferenceInstruction ri)
                        || !(ri.getReference() instanceof MethodReference call)
                        || !"Z".equals(call.getReturnType()) || call.getParameterTypes().size() != 1
                        || !LOCAL_THREAD_SUMMARY.equals(call.getParameterTypes().get(0).toString())) continue;
                    asked.add(call.toString());
                }
            }
        }
        if (asked.size() != 1) return List.of();
        String wanted = asked.iterator().next();
        var answers = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods())
            if (wanted.equals(hookId(method)) && isUnreadAnswer(method)) answers.add(method);
        if (answers.size() != 1) return List.of();
        // The hook hands the summary over straight out of its parameter register, so nothing may write that register.
        var answer = answers.get(0);
        int summary = answer.getImplementation().getRegisterCount() - 1;
        for (var instruction : instructions(answer))
            if (instruction.getOpcode().setsRegister() && instruction instanceof OneRegisterInstruction one
                && (one.getRegisterA() == summary || (instruction.getOpcode().setsWideRegister() && one.getRegisterA() + 1 == summary)))
                return List.of();
        return List.of(answer);
    }

    /**
     * unread_count_line: the unread-count snippet's own method that asks the shared unread answer, then reads the
     * summary's unread count and compares it with 1 straight away (const-wide 1, cmp-long, if-lez), with the hook
     * points free to take both calls. Mirrors findUnreadCountLine and validateUnreadCountLine in LocalRead.kt.
     */
    static List<Method> unreadCountLine(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) {
            if (!UNREAD_SNIPPET_CLASS.equals(cls.getType())) continue;
            for (var method : cls.getMethods())
                if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) && params(method).equals(List.of(LOCAL_THREAD_SUMMARY))
                    && unreadLineSite(method) != null) found.add(method);
        }
        return found.size() == 1 && unreadLineHookable(found.get(0)) ? found : List.of();
    }

    private static boolean summaryField(Instruction instruction, String type) {
        return instruction instanceof ReferenceInstruction ri && ri.getReference() instanceof FieldReference field
            && LOCAL_THREAD_SUMMARY.equals(field.getDefiningClass()) && type.equals(field.getType());
    }

    /** The answer's move-result index, the count's iget-wide index, the count's register and the summary's, or null. */
    private static int[] unreadLineSite(Method method) {
        var code = instructions(method);
        int ask = -1;
        for (int i = 0; i < code.size() && ask < 0; i++)
            if (code.get(i).getOpcode() == Opcode.INVOKE_STATIC && code.get(i) instanceof ReferenceInstruction ri
                && ri.getReference() instanceof MethodReference call && "Z".equals(call.getReturnType())
                && call.getParameterTypes().size() == 1 && LOCAL_THREAD_SUMMARY.equals(call.getParameterTypes().get(0).toString())) ask = i;
        if (ask < 0 || ask + 1 >= code.size() || code.get(ask + 1).getOpcode() != Opcode.MOVE_RESULT) return null;
        int countAt = -1;
        for (int i = ask + 2; i < code.size() && countAt < 0; i++)
            if (code.get(i).getOpcode() == Opcode.IGET_WIDE && summaryField(code.get(i), "J")) countAt = i;
        if (countAt < 0 || countAt + 3 >= code.size()) return null;
        var read = (TwoRegisterInstruction) code.get(countAt);
        var one = code.get(countAt + 1);
        if (one.getOpcode() != Opcode.CONST_WIDE_16 || ((WideLiteralInstruction) one).getWideLiteral() != 1L) return null;
        if (code.get(countAt + 2).getOpcode() != Opcode.CMP_LONG) return null;
        var compare = (ThreeRegisterInstruction) code.get(countAt + 2);
        if (compare.getRegisterB() != read.getRegisterA() || compare.getRegisterC() != ((OneRegisterInstruction) one).getRegisterA()) return null;
        var branch = code.get(countAt + 3);
        if (branch.getOpcode() != Opcode.IF_LEZ || ((OneRegisterInstruction) branch).getRegisterA() != compare.getRegisterA()) return null;
        boolean key = false;
        for (var instruction : code)
            if (instruction.getOpcode() == Opcode.IGET_OBJECT && summaryField(instruction, LOCAL_THREAD_KEY)) key = true;
        if (!key) return null;
        return new int[] {ask + 1, countAt, read.getRegisterA(), read.getRegisterB()};
    }

    /** validateUnreadCountLine: four-bit registers, the summary untouched, no jump or try at the hook points, and scratch registers free. */
    private static boolean unreadLineHookable(Method method) {
        var site = unreadLineSite(method);
        var code = instructions(method);
        int registers = method.getImplementation().getRegisterCount();
        int answerAt = site[0], countAt = site[1], count = site[2], summary = site[3];
        int answer = ((OneRegisterInstruction) code.get(answerAt)).getRegisterA();
        if (registers > 16 || summary != registers - 1) return false;
        for (int i = 0; i <= countAt; i++) if (writes(code.get(i), summary)) return false;
        var targets = mediaTargets(method);
        if (targets.contains(answerAt + 1) || targets.contains(countAt + 1)) return false;
        var addresses = new int[code.size() + 1];
        for (int i = 0; i < code.size(); i++) addresses[i + 1] = addresses[i] + code.get(i).getCodeUnits();
        for (var block : method.getImplementation().getTryBlocks())
            for (int i = answerAt; i <= countAt + 1; i++)
                if (addresses[i] >= block.getStartCodeAddress() && addresses[i] < block.getStartCodeAddress() + block.getCodeUnitCount()) return false;
        var askedFree = new ArrayList<Integer>();
        for (int r = 0; r < registers; r++)
            if (r != summary && r != answer && deadAt(method, code, answerAt + 1, r)) askedFree.add(r);
        if (askedFree.isEmpty()) return false;
        int askedKey = askedFree.get(0);
        boolean pair = false;
        for (int r : askedFree) if (r != askedKey && r + 1 != askedKey && askedFree.contains(r + 1)) pair = true;
        if (!pair) return false;
        for (int r = 0; r < registers; r++)
            if (r != summary && r != count && r != count + 1 && deadAt(method, code, countAt + 1, r)) return true;
        return false;
    }

    static final String BADGE_COUNT_TRACE = "UnreadInboxItemsCalculator.updateBadgeUnreadCount";
    static final String BADGE_TOTAL_LOG = " total=";
    static final List<String> BADGE_COUNT_PARAMETERS =
        List.of("Ljava/lang/String;", "Ljava/lang/String;", "I", "I", "I", "I", "I");
    /** The unread total is the fourth parameter. Mirrors BADGE_TOTAL_PARAMETER in UnreadBadge.kt. */
    static final int BADGE_TOTAL_PARAMETER = 3;

    static boolean hasBadgeCountShape(Method method) {
        return !AccessFlags.STATIC.isSet(method.getAccessFlags()) && "V".equals(method.getReturnType())
            && params(method).equals(BADGE_COUNT_PARAMETERS);
    }

    static boolean loadsBadgeString(Method method, String wanted) {
        for (var instruction : instructions(method))
            if (instruction instanceof ReferenceInstruction ri && ri.getReference() instanceof StringReference s
                && wanted.equals(s.getString())) return true;
        return false;
    }

    /**
     * Whether the count logs the register as its total, copied out within three instructions of the label, and the
     * entry is a spot nothing jumps onto and no try covers. Mirrors validateUnreadBadge in UnreadBadge.kt.
     */
    static boolean badgeCountHookable(Method method) {
        var implementation = method.getImplementation();
        if (implementation == null) return false;
        int first = implementation.getRegisterCount() - (BADGE_COUNT_PARAMETERS.size() + 1);
        if (first < 0) return false;
        int total = first + 1 + BADGE_TOTAL_PARAMETER;
        var code = instructions(method);
        int at = -1;
        for (int i = 0; i < code.size() && at < 0; i++)
            if (code.get(i) instanceof ReferenceInstruction ri && ri.getReference() instanceof StringReference s
                && BADGE_TOTAL_LOG.equals(s.getString())) at = i;
        if (at < 0) return false;
        boolean logged = false;
        for (int i = at + 1; i < Math.min(code.size(), at + 4); i++) {
            var op = code.get(i).getOpcode();
            if ((op == Opcode.MOVE || op == Opcode.MOVE_FROM16 || op == Opcode.MOVE_16)
                && ((TwoRegisterInstruction) code.get(i)).getRegisterB() == total) logged = true;
        }
        if (!logged || Media.mediaTargets(method).contains(0)) return false;
        for (var block : implementation.getTryBlocks()) if (block.getStartCodeAddress() == 0) return false;
        return true;
    }

    /** unread_badge: the one badge count, alone in its shape on its class. Mirrors findUnreadBadge in UnreadBadge.kt. */
    static List<Method> unreadBadge(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) {
            var shaped = new ArrayList<Method>();
            for (var method : cls.getMethods()) if (hasBadgeCountShape(method)) shaped.add(method);
            if (shaped.size() == 1 && loadsBadgeString(shaped.get(0), BADGE_COUNT_TRACE)) found.add(shaped.get(0));
        }
        return found.size() == 1 && badgeCountHookable(found.get(0)) ? found : List.of();
    }

    static final String GAMES_CALL_MODEL = "Lcom/facebook/rsys/call/gen/CallModel;";
    static final Set<Long> GAMES_FLAGS = Set.of(0x8101eb0001149cL, 0x8101eb000c149dL);

    /**
     * HideCallGames.kt's callGamesGate: an instance method with no parameters answering Z that reads CallModel's
     * converter, asks the model for capability 0x71 with the literal loaded just before the call, and reads both flags.
     */
    static boolean isCallGamesGate(Method method) {
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"Z".equals(method.getReturnType()) || !method.getParameterTypes().isEmpty()) return false;
        if (method.getImplementation() == null) return false;
        var code = instructions(method);
        boolean converter = false, capability = false;
        var flags = new HashSet<Long>();
        for (int at = 0; at < code.size(); at++) {
            var instruction = code.get(at);
            var opcode = instruction.getOpcode();
            if (opcode == Opcode.SGET_OBJECT && ((ReferenceInstruction) instruction).getReference() instanceof FieldReference field &&
                GAMES_CALL_MODEL.equals(field.getDefiningClass()) && "CONVERTER".equals(field.getName())) converter = true;
            if (opcode == Opcode.INVOKE_STATIC && ((ReferenceInstruction) instruction).getReference() instanceof MethodReference call &&
                "Z".equals(call.getReturnType()) && call.getParameterTypes().stream().map(CharSequence::toString).toList().equals(List.of(GAMES_CALL_MODEL, "I")) &&
                instruction instanceof FiveRegisterInstruction args && args.getRegisterCount() == 2) {
                Instruction loaded = null;
                for (int back = at - 1; back >= Math.max(0, at - 3); back--) {
                    if (code.get(back) instanceof OneRegisterInstruction one && one.getRegisterA() == args.getRegisterD()) { loaded = code.get(back); break; }
                }
                if (loaded != null && (loaded.getOpcode() == Opcode.CONST_4 || loaded.getOpcode() == Opcode.CONST_16 || loaded.getOpcode() == Opcode.CONST) &&
                    ((NarrowLiteralInstruction) loaded).getWideLiteral() == 0x71L) capability = true;
            }
            if ((opcode == Opcode.CONST_WIDE || opcode == Opcode.CONST_WIDE_16 || opcode == Opcode.CONST_WIDE_32 || opcode == Opcode.CONST_WIDE_HIGH16) &&
                instruction instanceof WideLiteralInstruction wide) flags.add(wide.getWideLiteral());
        }
        return converter && capability && flags.containsAll(GAMES_FLAGS);
    }

    /** hide_call_games: the call's games gate, with a free local for the switch. Mirrors findCallGames in HideCallGames.kt. */
    static List<Method> callGames(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (isCallGamesGate(method) && hasLocal(method)) found.add(method);
        return found;
    }

    static final String BUBBLE_KEYBOARD_THREAD = "SoftInputDetectorNoDi";
    static final String BUBBLE_KEYBOARD_FRAME = "Landroid/view/View;->getWindowVisibleDisplayFrame(Landroid/graphics/Rect;)V";

    /**
     * BubbleKeyboard.kt's bubbleKeyboardSite: a static (View, its own class, I, Z)V method with one two-register frame
     * call, then one own static (Context)I call whose move-result is added to that rect's top straight away, with the
     * view and rect unwritten in between, every register in four bits, no switch, and nothing branching onto the top read.
     */
    static boolean isBubbleKeyboardSite(Method method) {
        if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) || !"V".equals(method.getReturnType()) || method.getImplementation() == null) return false;
        String owner = method.getDefiningClass();
        if (!method.getParameterTypes().stream().map(CharSequence::toString).toList().equals(List.of("Landroid/view/View;", owner, "I", "Z"))) return false;
        var code = instructions(method);
        int frame = -1;
        for (int i = 0; i < code.size(); i++) {
            var opcode = code.get(i).getOpcode();
            if (opcode == Opcode.PACKED_SWITCH || opcode == Opcode.SPARSE_SWITCH) return false;
            if (opcode == Opcode.INVOKE_VIRTUAL && BUBBLE_KEYBOARD_FRAME.equals(ref(code.get(i)))) {
                if (frame >= 0) return false;
                frame = i;
            }
        }
        if (frame < 0 || !(code.get(frame) instanceof FiveRegisterInstruction frameCall) || frameCall.getRegisterCount() != 2) return false;
        int view = frameCall.getRegisterC(), rect = frameCall.getRegisterD();
        int height = -1;
        for (int i = frame + 1; i < code.size() - 3; i++) {
            if (code.get(i).getOpcode() == Opcode.INVOKE_STATIC && ((ReferenceInstruction) code.get(i)).getReference() instanceof MethodReference call &&
                owner.equals(call.getDefiningClass()) && "I".equals(call.getReturnType()) &&
                call.getParameterTypes().stream().map(CharSequence::toString).toList().equals(List.of("Landroid/content/Context;"))) {
                if (height >= 0) return false;
                height = i;
            }
        }
        if (height < 0 || code.get(height + 1).getOpcode() != Opcode.MOVE_RESULT) return false;
        int result = ((OneRegisterInstruction) code.get(height + 1)).getRegisterA();
        var top = code.get(height + 2);
        if (top.getOpcode() != Opcode.IGET || !"Landroid/graphics/Rect;->top:I".equals(ref(top)) || ((TwoRegisterInstruction) top).getRegisterB() != rect) return false;
        var sum = code.get(height + 3);
        if (sum.getOpcode() != Opcode.ADD_INT_2ADDR || ((TwoRegisterInstruction) sum).getRegisterB() != result ||
            ((TwoRegisterInstruction) sum).getRegisterA() != ((TwoRegisterInstruction) top).getRegisterA()) return false;
        for (int i = frame + 1; i < height + 2; i++) if (TopBar.writesRegister(code.get(i), view) || TopBar.writesRegister(code.get(i), rect)) return false;
        if (Math.max(view, Math.max(rect, result)) > 15) return false;
        int[] addresses = new int[code.size() + 1];
        for (int i = 0; i < code.size(); i++) addresses[i + 1] = addresses[i] + code.get(i).getCodeUnits();
        for (int i = 0; i < code.size(); i++) {
            if (code.get(i) instanceof OffsetInstruction jump && addresses[i] + jump.getCodeOffset() == addresses[height + 2]) return false;
        }
        return true;
    }

    /** bubble_keyboard: the keyboard detector's measure step. Mirrors findBubbleKeyboard in BubbleKeyboard.kt. */
    static List<Method> bubbleKeyboard(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) {
            boolean thread = false;
            for (var method : cls.getMethods()) {
                if (method.getImplementation() == null) continue;
                for (var instruction : method.getImplementation().getInstructions()) {
                    if (instruction.getOpcode() == Opcode.CONST_STRING && ((ReferenceInstruction) instruction).getReference() instanceof StringReference text &&
                        BUBBLE_KEYBOARD_THREAD.equals(text.getString())) thread = true;
                }
            }
            if (thread) for (var method : cls.getMethods()) if (isBubbleKeyboardSite(method)) found.add(method);
        }
        return found;
    }

    static final String OVERLAY_CONFIG_HOLDER = "Lcom/facebook/rsys/overlayconfigmanager/OverlayConfigManagerHolder;";
    static final String WEBRTC_AUDIO_TRACK = "Lorg/webrtc/voiceengine/WebRtcAudioTrack;";
    static final String WEBRTC_AUDIO_RECORD = "Lorg/webrtc/voiceengine/WebRtcAudioRecord;";

    static boolean isThreadRun(Method method) {
        return "run".equals(method.getName()) && "V".equals(method.getReturnType()) && params(method).isEmpty() && method.getImplementation() != null;
    }

    static String calledName(Instruction instruction) {
        return instruction instanceof ReferenceInstruction ri ? ri.getReference().toString() : null;
    }

    /** Where the playout thread hands a frame to the speaker, or -1. Mirrors playoutWriteAt in CallRecording.kt. */
    static int playoutWriteAt(Method method) {
        if (!isThreadRun(method)) return -1;
        var code = instructions(method);
        boolean reads = false;
        int at = -1, writes = 0;
        for (int i = 0; i < code.size(); i++) {
            String call = calledName(code.get(i));
            if (call == null) continue;
            if (call.startsWith(WEBRTC_AUDIO_TRACK + "->") && call.contains("nativeGetPlayoutData")) reads = true;
            if (code.get(i).getOpcode() == Opcode.INVOKE_VIRTUAL && "Landroid/media/AudioTrack;->write(Ljava/nio/ByteBuffer;II)I".equals(call)) {
                at = i;
                writes++;
            }
        }
        return reads && writes == 1 && !mediaTargets(method).contains(at) ? at : -1;
    }

    /** Where the record thread reads native's handle to hand a frame over, or -1. Mirrors recordHandoverAt in CallRecording.kt. */
    static int recordHandoverAt(Method method) {
        if (!isThreadRun(method)) return -1;
        var code = instructions(method);
        boolean reads = false;
        int hand = -1, hands = 0;
        for (int i = 0; i < code.size(); i++) {
            String call = calledName(code.get(i));
            if (call == null) continue;
            if ("Landroid/media/AudioRecord;->read(Ljava/nio/ByteBuffer;I)I".equals(call)) reads = true;
            if (call.startsWith(WEBRTC_AUDIO_RECORD + "->") && call.contains("nativeDataIsRecorded")) {
                hand = i;
                hands++;
            }
        }
        if (!reads || hands != 1 || hand == 0) return -1;
        var before = code.get(hand - 1);
        if (before.getOpcode() != Opcode.IGET_WIDE || !(WEBRTC_AUDIO_RECORD + "->nativeAudioRecord:J").equals(calledName(before))) return -1;
        int handle = ((TwoRegisterInstruction) before).getRegisterA();
        if (!(code.get(hand) instanceof FiveRegisterInstruction args) || args.getRegisterCount() != 4 || args.getRegisterE() != handle ||
            args.getRegisterF() != handle + 1 || handle + 1 > 15) return -1;
        return mediaTargets(method).contains(hand - 1) ? -1 : hand - 1;
    }

    /** call_recording: where Java hands native its config layers, playout's two switches and the two audio threads. Mirrors CallRecording.kt. */
    static List<Method> callRecording(List<ClassDef> classes) {
        var holders = new ArrayList<Method>();
        var starts = new ArrayList<Method>();
        var stops = new ArrayList<Method>();
        var playouts = new ArrayList<Method>();
        var records = new ArrayList<Method>();
        for (var cls : classes) {
            for (var method : cls.getMethods()) {
                if (method.getImplementation() == null) continue;
                boolean plain = params(method).isEmpty() && "Z".equals(method.getReturnType());
                if (OVERLAY_CONFIG_HOLDER.equals(method.getDefiningClass()) && "<init>".equals(method.getName()) && params(method).equals(List.of("Ljava/util/ArrayList;"))) holders.add(method);
                if (plain && WEBRTC_AUDIO_TRACK.equals(method.getDefiningClass()) && "startPlayout".equals(method.getName())) starts.add(method);
                if (plain && WEBRTC_AUDIO_TRACK.equals(method.getDefiningClass()) && "stopPlayout".equals(method.getName())) stops.add(method);
                if (playoutWriteAt(method) >= 0) playouts.add(method);
                if (recordHandoverAt(method) >= 0) records.add(method);
            }
        }
        if (holders.size() != 1 || starts.size() != 1 || stops.size() != 1 || playouts.size() != 1 || records.size() != 1) return List.of();
        return List.of(holders.get(0), starts.get(0), stops.get(0), playouts.get(0), records.get(0));
    }

    static final String HEADER_DRAWABLE = "Landroid/graphics/drawable/Drawable;";
    static final String HEADER_SCALE = "Landroid/widget/ImageView$ScaleType;";

    /** The memoed Drawable cast in the chat list wordmark's render, or -1: invoke-static (scope, Function0, Object[]) Object, move-result, check-cast. */
    static int homeHeaderCast(Method method) {
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || params(method).size() != 1) return -1;
        var code = instructions(method);
        var refs = new HashSet<String>();
        boolean colors = false, image = false;
        for (var i : code) {
            String ref = ref(i);
            if (ref == null) continue;
            refs.add(ref);
            if (i.getOpcode() == Opcode.INVOKE_INTERFACE && ref.startsWith("Lcom/facebook/mig/scheme/interfaces/MigColorScheme;->")) colors = true;
            if (i.getOpcode() == Opcode.INVOKE_STATIC && ((ReferenceInstruction) i).getReference() instanceof MethodReference call) {
                var types = new ArrayList<String>();
                for (var t : call.getParameterTypes()) types.add(t.toString());
                if (types.size() == 4 && HEADER_DRAWABLE.equals(types.get(0)) && HEADER_SCALE.equals(types.get(1)) && "Z".equals(types.get(3))) image = true;
            }
        }
        if (!refs.contains(HEADER_SCALE + "->FIT_START:" + HEADER_SCALE) || !refs.contains(HEADER_SCALE + "->FIT_END:" + HEADER_SCALE) || !colors || !image) return -1;
        int found = -1;
        for (int at = 2; at < code.size(); at++) {
            var cast = code.get(at);
            if (cast.getOpcode() != Opcode.CHECK_CAST || !HEADER_DRAWABLE.equals(ref(cast))) continue;
            var moved = code.get(at - 1);
            var memo = code.get(at - 2);
            if (moved.getOpcode() != Opcode.MOVE_RESULT_OBJECT || register(moved) != register(cast) || memo.getOpcode() != Opcode.INVOKE_STATIC
                || !(((ReferenceInstruction) memo).getReference() instanceof MethodReference call) || !"Ljava/lang/Object;".equals(call.getReturnType())) continue;
            var types = new ArrayList<String>();
            for (var t : call.getParameterTypes()) types.add(t.toString());
            if (types.size() != 3 || !"Lkotlin/jvm/functions/Function0;".equals(types.get(1)) || !"[Ljava/lang/Object;".equals(types.get(2))) continue;
            if (found >= 0) return -1;
            found = at;
        }
        return found < 0 || mediaTargets(method).contains(found + 1) ? -1 : found;
    }

    /** home_header: the chat list wordmark's render, the only method with its shape. Mirrors HomeHeader.kt. */
    static List<Method> homeHeader(List<ClassDef> classes) {
        var renders = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (homeHeaderCast(method) >= 0) renders.add(method);
        return renders.size() == 1 ? List.of(renders.get(0)) : List.of();
    }

    static final String PHONE_ID_PROVIDER = ".provider.phoneid";
    static final String GET_PHONE_ID = "com.facebook.GET_PHONE_ID";
    static final String INSTALLED_PACKAGES_CALL = "getInstalledPackages(I)Ljava/util/List;";

    static List<String> methodCalls(Method method) {
        var called = new ArrayList<String>();
        for (var i : instructions(method))
            if (i instanceof ReferenceInstruction ri && ri.getReference() instanceof MethodReference call) called.add(call.toString());
        return called;
    }

    static final String PACKAGE_MANAGER = "Landroid/content/pm/PackageManager;";

    /**
     * The PackageManager method an instruction calls, as "name(params)return", straight or through Morphe's Spoof
     * signature wrapper, a static that takes the manager first (#174). Mirrors PackageManagerCalls.kt.
     */
    static String packageManagerCall(Instruction i) {
        if (!(i instanceof ReferenceInstruction ri) || !(ri.getReference() instanceof MethodReference call)) return null;
        var parameters = new ArrayList<String>();
        for (var t : call.getParameterTypes()) parameters.add(t.toString());
        boolean manager = PACKAGE_MANAGER.equals(call.getDefiningClass());
        switch (i.getOpcode()) {
            case INVOKE_VIRTUAL, INVOKE_VIRTUAL_RANGE -> { if (!manager) return null; }
            case INVOKE_STATIC, INVOKE_STATIC_RANGE -> {
                if (manager || parameters.isEmpty() || !PACKAGE_MANAGER.equals(parameters.get(0))) return null;
                parameters.remove(0);
            }
            default -> { return null; }
        }
        return call.getName() + "(" + String.join("", parameters) + ")" + call.getReturnType();
    }

    static List<String> params(Method method) {
        var params = new ArrayList<String>();
        for (var t : method.getParameterTypes()) params.add(t.toString());
        return params;
    }

    /**
     * phone_id_sync: the phoneid requester's static (requester)ArrayList with one getInstalledPackages call, and its
     * instance (String)V that sends GET_PHONE_ID as an ordered broadcast. Taken only while one class holds every
     * phoneid provider query, the sync takes the list and is the app's only GET_PHONE_ID sender, and every other caller
     * of a query also calls the list. Mirrors PhoneIdSync.kt.
     */
    static List<Method> phoneIdSync(List<ClassDef> classes) {
        // A set by type, like the patch's: a class two dex files both carry is one requester, the first copy.
        var requesters = new LinkedHashSet<ClassDef>();
        for (var cls : classes) for (var method : cls.getMethods())
            if (literals(method).contains(PHONE_ID_PROVIDER)) { requesters.add(cls); break; }
        if (requesters.size() != 1) return List.of();
        var requester = requesters.iterator().next();
        var lists = new ArrayList<Method>();
        var syncs = new ArrayList<Method>();
        var queries = new HashSet<String>();
        for (var method : requester.getMethods()) {
            boolean isStatic = AccessFlags.STATIC.isSet(method.getAccessFlags());
            var called = methodCalls(method);
            if (isStatic && "Ljava/util/ArrayList;".equals(method.getReturnType()) && params(method).equals(List.of(requester.getType())) &&
                instructions(method).stream().filter(i -> INSTALLED_PACKAGES_CALL.equals(packageManagerCall(i))).count() == 1) lists.add(method);
            if (!isStatic && "V".equals(method.getReturnType()) && params(method).equals(List.of("Ljava/lang/String;")) &&
                literals(method).contains(GET_PHONE_ID) && called.stream().anyMatch(c -> c.contains(";->sendOrderedBroadcast("))) syncs.add(method);
            if (literals(method).contains(PHONE_ID_PROVIDER)) queries.add(hookId(method));
        }
        if (lists.size() != 1 || syncs.size() != 1) return List.of();
        String list = hookId(lists.get(0)), sync = hookId(syncs.get(0));
        if (!methodCalls(syncs.get(0)).contains(list)) return List.of();
        var senders = new ArrayList<String>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (literals(method).contains(GET_PHONE_ID)) senders.add(hookId(method));
            var called = methodCalls(method);
            if (queries.contains(hookId(method)) || called.stream().noneMatch(queries::contains)) continue;
            if (!hookId(method).equals(sync) && !called.contains(list)) return List.of();
        }
        if (!senders.equals(List.of(sync))) return List.of();
        return List.of(lists.get(0), syncs.get(0));
    }

    /** One side of a picked row in Message storage. Mirrors RecoveryArm in RecoveryCodeRow.kt. */
    private record RecoveryArm(int titleRegister, String label, int owner, int text, int codeRegister) { }

    /** "Create PIN" and "Generate 40-character code", then the armeabi-v7a builds' ids. Mirrors RECOVERY_ROW_TITLES. */
    private static final Set<List<Integer>> RECOVERY_ROW_TITLES = Set.of(List.of(0x7f1417ea, 0x7f1417ec), List.of(0x7f1417ec, 0x7f1417ee));

    private static final Set<Opcode> RECOVERY_MOVES = Set.of(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16,
        Opcode.MOVE, Opcode.MOVE_FROM16, Opcode.MOVE_16);

    private static List<Integer> recoveryArguments(Instruction i) {
        var used = new ArrayList<Integer>();
        if (i instanceof RegisterRangeInstruction range) for (int n = 0; n < range.getRegisterCount(); n++) used.add(range.getStartRegister() + n);
        if (!(i instanceof FiveRegisterInstruction call)) return used;
        int[] all = {call.getRegisterC(), call.getRegisterD(), call.getRegisterE(), call.getRegisterF(), call.getRegisterG()};
        for (int n = 0; n < call.getRegisterCount(); n++) used.add(all[n]);
        return used;
    }

    private static MethodReference recoveryCall(Instruction i) {
        return i instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference m ? m : null;
    }

    private static List<String> recoveryTypes(MethodReference m) {
        return m.getParameterTypes().stream().map(Object::toString).toList();
    }

    /** The four instructions of a side, or null. Mirrors recoveryArm in RecoveryCodeRow.kt. */
    private static RecoveryArm recoveryArm(List<Instruction> code, int at) {
        if (at < 0 || at + 3 >= code.size()) return null;
        var title = code.get(at); var lookup = code.get(at + 1); var result = code.get(at + 2); var rowCode = code.get(at + 3);
        if (title.getOpcode() != Opcode.CONST || result.getOpcode() != Opcode.MOVE_RESULT_OBJECT ||
            rowCode.getOpcode() != Opcode.CONST_4 && rowCode.getOpcode() != Opcode.CONST_16) return null;
        int titleRegister = ((OneRegisterInstruction) title).getRegisterA();
        var label = recoveryCall(lookup); var arguments = recoveryArguments(lookup);
        if (lookup.getOpcode() != Opcode.INVOKE_STATIC || label == null || arguments.size() != 2 || arguments.get(1) != titleRegister) return null;
        var types = recoveryTypes(label);
        if (!"Ljava/lang/String;".equals(label.getReturnType()) || types.isEmpty() || !"I".equals(types.get(types.size() - 1))) return null;
        return new RecoveryArm(titleRegister, label.toString(), arguments.get(0), ((OneRegisterInstruction) result).getRegisterA(),
            ((OneRegisterInstruction) rowCode).getRegisterA());
    }

    /** What a register holds: what the side and the shared code put there, else whatever it held before, which is noted. */
    private static String recoveryHolds(Map<Integer, String> held, Set<Integer> borrowed, int register) {
        if (held.containsKey(register)) return held.get(register);
        borrowed.add(register);
        return "before";
    }

    /** Whether both sides go on to make, build and add the row at this index. Mirrors recoveryRow in RecoveryCodeRow.kt. */
    private static boolean recoveryRow(List<Instruction> code, int at, RecoveryArm arm, String page) {
        if (at + 1 >= code.size()) return false;
        var held = new HashMap<Integer, String>(); var borrowed = new HashSet<Integer>(Set.of(arm.owner()));
        held.put(arm.titleRegister(), "title"); held.put(arm.text(), "text"); held.put(arm.codeRegister(), "code");
        var action = code.get(at); var init = code.get(at + 1);
        if (action.getOpcode() != Opcode.NEW_INSTANCE || init.getOpcode() != Opcode.INVOKE_DIRECT) return false;
        int actionRegister = ((OneRegisterInstruction) action).getRegisterA();
        held.put(actionRegister, "action");
        var made = recoveryCall(init); var madeWith = recoveryArguments(init);
        if (!made.getDefiningClass().equals(((ReferenceInstruction) action).getReference().toString()) || !"<init>".equals(made.getName())
            || !recoveryTypes(made).equals(List.of("Ljava/lang/Object;", "I"))
            || !madeWith.stream().map(r -> recoveryHolds(held, borrowed, r)).toList().equals(List.of("action", "before", "code"))
            || madeWith.get(0) != actionRegister) return false;
        int next = at + 2;
        for (; ; next++) {
            if (next >= code.size()) return false;
            var step = code.get(next);
            if (RECOVERY_MOVES.contains(step.getOpcode())) {
                held.put(((TwoRegisterInstruction) step).getRegisterA(), recoveryHolds(held, borrowed, ((TwoRegisterInstruction) step).getRegisterB()));
            } else if ((step.getOpcode() == Opcode.CONST_4 || step.getOpcode() == Opcode.CONST_16) && ((NarrowLiteralInstruction) step).getNarrowLiteral() == 0) {
                held.put(((OneRegisterInstruction) step).getRegisterA(), "null");
            } else break;
            if (next - at - 1 > 6) return false;
        }
        if (next + 2 >= code.size()) return false;
        var built = code.get(next); var row = code.get(next + 1); var added = code.get(next + 2);
        var build = recoveryCall(built);
        if (built.getOpcode() != Opcode.INVOKE_STATIC_RANGE || build == null || !build.getDefiningClass().equals(page) || !build.getReturnType().startsWith("L")) return false;
        var types = recoveryTypes(build); var buildWith = recoveryArguments(built);
        if (types.size() != 6 || !types.get(0).startsWith("L") || buildWith.size() != 6 || !types.subList(1, 6).equals(
            List.of("Ljava/lang/String;", "Ljava/lang/String;", "Lkotlin/jvm/functions/Function0;", "Z", "Z"))) return false;
        var given = buildWith.stream().map(r -> recoveryHolds(held, borrowed, r)).toList();
        if (!given.get(0).equals("null") || !given.get(1).equals("text") || !Set.of("null", "before").contains(given.get(2)) ||
            !given.subList(3, 6).equals(List.of("action", "before", "before"))) return false;
        if (row.getOpcode() != Opcode.MOVE_RESULT_OBJECT) return false;
        held.put(((OneRegisterInstruction) row).getRegisterA(), "row");
        var add = recoveryCall(added);
        if (added.getOpcode() != Opcode.INVOKE_VIRTUAL || add == null || !"V".equals(add.getReturnType()) || !recoveryTypes(add).equals(List.of(build.getReturnType()))
            || !recoveryArguments(added).stream().map(r -> recoveryHolds(held, borrowed, r)).toList().equals(List.of("before", "row"))) return false;
        return borrowed.stream().noneMatch(held::containsKey);
    }

    /** Whether this is the Message storage page's render method. Mirrors recoveryCodeSite in RecoveryCodeRow.kt. */
    private static boolean isRecoveryCodeRender(Method method) {
        if (!"render".equals(method.getName()) || AccessFlags.STATIC.isSet(method.getAccessFlags()) || "V".equals(method.getReturnType())
            || method.getParameterTypes().size() != 1 || method.getImplementation() == null) return false;
        var code = instructions(method);
        var picks = new ArrayList<int[]>();
        for (int at = 0; at < code.size(); at++) {
            if (code.get(at).getOpcode() != Opcode.IF_EQZ) continue;
            var chosen = recoveryArm(code, at + 1);
            if (chosen == null || chosen.titleRegister() != ((OneRegisterInstruction) code.get(at)).getRegisterA() ||
                !recoveryRow(code, at + 5, chosen, method.getDefiningClass())) continue;
            int elseAt = mediaTarget(code, at);
            if (!chosen.equals(recoveryArm(code, elseAt)) || elseAt + 4 >= code.size()) continue;
            var back = code.get(elseAt + 4).getOpcode();
            if (back != Opcode.GOTO && back != Opcode.GOTO_16 && back != Opcode.GOTO_32 || mediaTarget(code, elseAt + 4) != at + 5) continue;
            picks.add(new int[] {at + 1, ((NarrowLiteralInstruction) code.get(elseAt)).getNarrowLiteral()});
        }
        return picks.size() == 2 && RECOVERY_ROW_TITLES.contains(List.of(picks.get(0)[1], picks.get(1)[1]))
            && !mediaTargets(method).contains(picks.get(1)[0]);
    }

    /** recovery_code_row: the page's render method, only while exactly one method has its shape. Mirrors findRecoveryCodeRow. */
    static List<Method> recoveryCodeRow(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (isRecoveryCodeRender(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    private static final String NOTE_SCREEN = "Lcom/facebook/presence/note/ui/creation/NotesCreationFragment;";

    private static FieldReference noteField(Instruction i) {
        return i instanceof ReferenceInstruction r && r.getReference() instanceof FieldReference f ? f : null;
    }

    /** Whether the instruction at storeAt stores the note's text filter after its limit. Mirrors noteLimitAt in LongerNotes.kt. */
    private static boolean isNoteLimitStore(Method method, List<Instruction> code, int storeAt) {
        var store = code.get(storeAt);
        if (store.getOpcode() != Opcode.IPUT_OBJECT) return false;
        var filterField = noteField(store);
        if (filterField == null || !"Landroid/text/InputFilter;".equals(filterField.getType())) return false;
        int filter = ((TwoRegisterInstruction) store).getRegisterA();
        int composer = ((TwoRegisterInstruction) store).getRegisterB();
        int at = storeAt - 1;
        for (; at >= 0; at--) {
            var i = code.get(at);
            var field = noteField(i);
            if (i.getOpcode() == Opcode.IPUT && field != null && field.getDefiningClass().equals(filterField.getDefiningClass())
                && "I".equals(field.getType()) && ((TwoRegisterInstruction) i).getRegisterB() == composer) break;
            if (CompatReport.writes(i, filter) || CompatReport.writes(i, composer)) return false;
        }
        if (at < 0) return false;
        int limit = ((TwoRegisterInstruction) code.get(at)).getRegisterA();
        int loadAt = at - 1;
        while (loadAt >= 0 && !CompatReport.writes(code.get(loadAt), limit)) loadAt--;
        if (loadAt < 0) return false;
        var load = code.get(loadAt);
        if (load.getOpcode() != Opcode.CONST_16 || ((NarrowLiteralInstruction) load).getNarrowLiteral() != 60) return false;
        var targets = mediaTargets(method);
        for (int i = loadAt + 1; i <= storeAt; i++) if (targets.contains(i) || code.get(i) instanceof OffsetInstruction) return false;
        return true;
    }

    /** Whether the method hands the note limit to the composer in exactly one place. Mirrors noteLimitSite. */
    private static boolean hasNoteLimitSite(Method method) {
        if (method.getImplementation() == null) return false;
        var code = instructions(method);
        int sites = 0;
        for (int at = 0; at < code.size(); at++) if (isNoteLimitStore(method, code, at)) sites++;
        return sites == 1;
    }

    /** longer_notes: the note screen's state method, only while exactly one method has its shape. Mirrors findLongerNotes. */
    static List<Method> longerNotes(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) {
            if (!NOTE_SCREEN.equals(cls.getType())) continue;
            for (var method : cls.getMethods()) if (hasNoteLimitSite(method)) found.add(method);
        }
        return found.size() == 1 ? found : List.of();
    }

    private static final String SEARCH_LIST = "Lcom/google/common/collect/ImmutableList;";
    private static final String THREAD_LAUNCHER_SPEC = "messaging.navigation.threadviewlauncher.ThreadViewLauncherSpec";

    private static List<String> searchTypes(Method m) {
        return m.getParameterTypes().stream().map(Object::toString).toList();
    }

    /** The register holding parameter index (0 is the first after this), or -1. Mirrors argumentRegister in SearchSections.kt. */
    private static int searchParameter(Method m, int index) {
        if (m.getImplementation() == null) return -1;
        var types = searchTypes(m);
        int words = 0, before = 0;
        for (int n = 0; n < types.size(); n++) {
            int size = "J".equals(types.get(n)) || "D".equals(types.get(n)) ? 2 : 1;
            words += size;
            if (n < index) before += size;
        }
        int self = AccessFlags.STATIC.isSet(m.getAccessFlags()) ? 0 : 1;
        int first = m.getImplementation().getRegisterCount() - words - self;
        return first < 0 ? -1 : first + self + before;
    }

    /** Mirrors searchSectionsList in SearchSections.kt. */
    private static boolean isSearchResultConstructor(Method m) {
        return "<init>".equals(m.getName()) && !AccessFlags.STATIC.isSet(m.getAccessFlags()) && "V".equals(m.getReturnType())
            && searchTypes(m).equals(List.of(SEARCH_LIST, "Ljava/lang/Integer;", "I")) && m.getImplementation() != null
            && !mediaTargets(m).contains(0) && searchParameter(m, 0) >= 0;
    }

    /** Mirrors searchItemsSite in SearchSections.kt. */
    private static boolean isSearchSectionConstructor(Method m, String type) {
        if (!"<init>".equals(m.getName()) || AccessFlags.STATIC.isSet(m.getAccessFlags()) || !"V".equals(m.getReturnType())) return false;
        // 589's constructor takes a Set before the flag, after the two Integers 588's took.
        if (!searchTypes(m).equals(List.of(type, SEARCH_LIST, "Lcom/google/common/collect/ImmutableMap;", "Ljava/lang/Integer;",
            "Ljava/lang/Integer;", "Ljava/lang/String;", "Ljava/util/Set;", "Z"))) return false;
        if (m.getImplementation() == null || mediaTargets(m).contains(0)) return false;
        int first = searchParameter(m, 0);
        return first >= 0 && searchParameter(m, 1) == first + 1;
    }

    /** Mirrors aiChatOpenParams in SearchSections.kt. */
    private static boolean isAiChatLauncher(Method m) {
        if (AccessFlags.STATIC.isSet(m.getAccessFlags()) || !"Z".equals(m.getReturnType()) || m.getImplementation() == null) return false;
        var types = searchTypes(m);
        if (types.size() != 4 || !"Landroid/content/Context;".equals(types.get(0)) || !"Lcom/facebook/auth/usersession/FbUserSession;".equals(types.get(2))
            || !"Lcom/facebook/messaging/threadview/params/ThreadViewParams;".equals(types.get(3))) return false;
        return searchParameter(m, 0) - 1 >= 1 && !mediaTargets(m).contains(0);
    }

    /** search_sections: the result constructor of the class the people search source returns. Mirrors findSearchSections. */
    static List<Method> searchSections(List<ClassDef> classes) {
        var results = new LinkedHashSet<String>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !method.getReturnType().startsWith("L") || method.getImplementation() == null) continue;
            var strings = stringsOf(method);
            if (strings.contains("PeopleYouMayKnowSectionDataSource") && strings.contains("Failed to load people you may know")) results.add(method.getReturnType());
        }
        if (results.size() != 1) return List.of();
        String result = results.iterator().next();
        for (var cls : classes) {
            if (!cls.getType().equals(result)) continue;
            var found = new ArrayList<Method>();
            for (var method : cls.getMethods()) if (isSearchResultConstructor(method)) found.add(method);
            return found.size() == 1 ? found : List.of();
        }
        return List.of();
    }

    /** search_items: the section constructor that takes the enum of section types first. Mirrors findSearchItems. */
    static List<Method> searchItems(List<ClassDef> classes) {
        var enums = new ArrayList<String>();
        for (var cls : classes) {
            if (!"Ljava/lang/Enum;".equals(cls.getSuperclass())) continue;
            for (var method : cls.getMethods())
                if ("<clinit>".equals(method.getName()) && method.getImplementation() != null && stringsOf(method).contains("NULL_STATE_AI_BOTS")) {
                    enums.add(cls.getType());
                    break;
                }
        }
        if (enums.size() != 1) return List.of();
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (isSearchSectionConstructor(method, enums.get(0))) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    /** ai_chat_open: the chat launcher that names its own spec. Mirrors findAiChatOpen. */
    static List<Method> aiChatOpen(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (!isAiChatLauncher(method)) continue;
            if (stringsOf(method).contains(THREAD_LAUNCHER_SPEC)) found.add(method);
        }
        return found.size() == 1 ? found : List.of();
    }

    private static final List<String> OWN_TILE_CONSTRUCTOR = List.of("Lcom/facebook/auth/usersession/FbUserSession;",
        "Lcom/facebook/messaging/inbox/units/StaticUnitConfig;", "Lcom/facebook/messaging/montage/model/MontageBucketPreview;",
        "Lcom/facebook/presence/api/model/NoteWithUserInfo;");

    /**
     * Mirrors storyCreateTileRegister in StoryCreateTile.kt: five lists last, the own tile two arguments before them
     * (first of seven in 589, second of eight up to 588).
     */
    private static boolean isStoryTrayBuilder(Method m) {
        if (AccessFlags.STATIC.isSet(m.getAccessFlags()) || !SEARCH_LIST.equals(m.getReturnType()) || m.getImplementation() == null) return false;
        var params = searchTypes(m);
        int n = params.size();
        if (n < 7 || n > 8) return false;
        for (int i = 0; i < n; i++) {
            boolean list = SEARCH_LIST.equals(params.get(i));
            if (i >= n - 5 ? !list : list || !params.get(i).startsWith("L")) return false;
        }
        return !mediaTargets(m).contains(0) && searchParameter(m, n - 7) >= 0;
    }

    /** story_create_tile: the stories row builder that logs its presence check. Mirrors findStoryCreateTile. */
    static List<Method> storyCreateTile(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            int n = method.getParameterTypes().size();
            if (!SEARCH_LIST.equals(method.getReturnType()) || n < 7 || n > 8 || method.getImplementation() == null) continue;
            if (stringsOf(method).contains("invalid_facebook_user_presence") && isStoryTrayBuilder(method)) found.add(method);
        }
        if (found.size() != 1) return List.of();
        var builder = found.get(0);
        String tile = builder.getParameterTypes().get(builder.getParameterTypes().size() - 7).toString();
        for (var cls : classes) {
            if (!cls.getType().equals(tile)) continue;
            for (var method : cls.getMethods())
                if ("<init>".equals(method.getName()) && searchTypes(method).equals(OWN_TILE_CONSTRUCTOR)) return found;
            return List.of();
        }
        return List.of();
    }

    private static List<String> typeNames(List<? extends CharSequence> types) {
        var names = new ArrayList<String>();
        for (var type : types) names.add(type.toString());
        return names;
    }

    private static final List<String> SOUND_PICKER_TYPES = List.of("Lcom/facebook/auth/usersession/FbUserSession;",
        "Lcom/facebook/messaging/model/messages/Message;", "Z", "Z");

    /** Mirrors isSoundCheck in OpenChatSound.kt: an in-app sounds check of the session, `(FbUserSession)Z`. */
    private static boolean isSoundCheck(Instruction i, int session) {
        if (i.getOpcode() != Opcode.INVOKE_VIRTUAL || !(((ReferenceInstruction) i).getReference() instanceof MethodReference call)) return false;
        return "Z".equals(call.getReturnType()) && typeNames(call.getParameterTypes()).equals(List.of("Lcom/facebook/auth/usersession/FbUserSession;"))
            && ((FiveRegisterInstruction) i).getRegisterCount() == 2 && ((FiveRegisterInstruction) i).getRegisterD() == session;
    }

    /** Mirrors openChatSite in OpenChatSound.kt, on the stock shape: the dropped in-app sounds check and the in-app sound call. */
    private static boolean hasOpenChatSite(Method m) {
        if (AccessFlags.STATIC.isSet(m.getAccessFlags()) || !"Z".equals(m.getReturnType()) || m.getImplementation() == null) return false;
        if (!typeNames(m.getParameterTypes()).equals(SOUND_PICKER_TYPES)) return false;
        var soundStrings = stringsOf(m);
        if (!soundStrings.contains("notif_processing") || !soundStrings.contains("Play sound")) return false;
        var code = instructions(m);
        int session = m.getImplementation().getRegisterCount() - 4;
        int play = -1;
        for (int i = 0; i < code.size(); i++) {
            if (code.get(i).getOpcode() != Opcode.INVOKE_VIRTUAL || !(((ReferenceInstruction) code.get(i)).getReference() instanceof MethodReference call)) continue;
            if (!"V".equals(call.getReturnType()) || !typeNames(call.getParameterTypes()).equals(List.of("Lcom/facebook/auth/usersession/FbUserSession;", "Ljava/lang/String;"))) continue;
            if (play >= 0) return false;
            play = i;
        }
        if (play < 3) return false;
        var playCall = (FiveRegisterInstruction) code.get(play);
        if (playCall.getRegisterCount() != 3 || playCall.getRegisterD() != session) return false;
        int soundName = playCall.getRegisterE();
        var soundStart = code.get(play - 3);
        if (!Set.of(Opcode.CONST_4, Opcode.CONST_16, Opcode.CONST).contains(soundStart.getOpcode()) || ((OneRegisterInstruction) soundStart).getRegisterA() != soundName) return false;
        var soundLookup = code.get(play - 2);
        if (soundLookup.getOpcode() != Opcode.INVOKE_STATIC || !(((ReferenceInstruction) soundLookup).getReference() instanceof MethodReference lookupCall)) return false;
        if (!"Ljava/lang/String;".equals(lookupCall.getReturnType()) || !typeNames(lookupCall.getParameterTypes()).equals(List.of("I"))
            || ((FiveRegisterInstruction) soundLookup).getRegisterC() != soundName) return false;
        var soundResult = code.get(play - 1);
        if (soundResult.getOpcode() != Opcode.MOVE_RESULT_OBJECT || ((OneRegisterInstruction) soundResult).getRegisterA() != soundName) return false;
        int dropped = -1;
        for (int i = 0; i + 1 < code.size(); i++) {
            if (!isSoundCheck(code.get(i), session) || code.get(i + 1).getOpcode() != Opcode.RETURN) continue;
            if (dropped >= 0) return false;
            dropped = i;
        }
        return dropped >= 0 && ((FiveRegisterInstruction) code.get(dropped)).getRegisterC() != playCall.getRegisterC();
    }

    /** open_chat_sound: the one message sound picker with a dropped in-app sounds check. Mirrors findOpenChatSound. */
    static List<Method> openChatSound(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (hasOpenChatSite(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    private static final String RAW_SOUND_OPEN = "Landroid/content/res/Resources;->openRawResourceFd(I)Landroid/content/res/AssetFileDescriptor;";
    private static final String RAW_SOUND_HOOK = "Lapp/hushmessenger/extension/OwnChatSounds;->rawSound(Landroid/content/res/Resources;I)Landroid/content/res/AssetFileDescriptor;";
    private static final String RAW_SOUND_SOURCE = "Landroid/media/MediaPlayer;->setDataSource(Ljava/io/FileDescriptor;JJ)V";
    private static final List<String> RAW_SOUND_READS = List.of("Landroid/content/res/AssetFileDescriptor;->getFileDescriptor()Ljava/io/FileDescriptor;",
        "Landroid/content/res/AssetFileDescriptor;->getStartOffset()J", "Landroid/content/res/AssetFileDescriptor;->getLength()J",
        "Landroid/content/res/AssetFileDescriptor;->close()V");

    private static String rawSoundCall(Instruction i) {
        return i instanceof ReferenceInstruction ri && ri.getReference() instanceof MethodReference call ? call.toString() : null;
    }

    /** Mirrors rawSoundSite in OwnChatSounds.kt: the player's one raw sound open, stock or hooked, feeding the player. */
    private static boolean hasRawSoundSite(Method m) {
        if (!AccessFlags.STATIC.isSet(m.getAccessFlags()) || !"Z".equals(m.getReturnType()) || m.getImplementation() == null) return false;
        if (!typeNames(m.getParameterTypes()).equals(List.of(m.getDefiningClass(), "F", "I", "I", "Z"))) return false;
        var code = instructions(m);
        int id = m.getImplementation().getRegisterCount() - 3;
        var stock = new ArrayList<Integer>();
        var hooked = new ArrayList<Integer>();
        for (int i = 0; i < code.size(); i++) {
            var called = rawSoundCall(code.get(i));
            if (code.get(i).getOpcode() == Opcode.INVOKE_VIRTUAL && RAW_SOUND_OPEN.equals(called)) stock.add(i);
            if (code.get(i).getOpcode() == Opcode.INVOKE_STATIC && RAW_SOUND_HOOK.equals(called)) hooked.add(i);
        }
        int at;
        if (stock.size() == 1 && hooked.isEmpty()) at = stock.get(0);
        else if (stock.isEmpty() && hooked.size() == 1) at = hooked.get(0);
        else return false;
        var open = (FiveRegisterInstruction) code.get(at);
        if (open.getRegisterCount() != 2 || open.getRegisterD() != id || at + 1 >= code.size()) return false;
        var result = code.get(at + 1);
        if (result.getOpcode() != Opcode.MOVE_RESULT_OBJECT) return false;
        int descriptor = ((OneRegisterInstruction) result).getRegisterA();
        var reads = new HashSet<String>();
        int sources = 0;
        for (var i : code) {
            var called = rawSoundCall(i);
            if (RAW_SOUND_SOURCE.equals(called)) sources++;
            if (called != null && i.getOpcode() == Opcode.INVOKE_VIRTUAL && ((FiveRegisterInstruction) i).getRegisterCount() == 1
                && ((FiveRegisterInstruction) i).getRegisterC() == descriptor) reads.add(called);
        }
        return reads.containsAll(RAW_SOUND_READS) && sources == 1;
    }

    /** own_chat_sounds: the one chat sound player whose raw sound open the extension takes. Mirrors findOwnChatSounds. */
    static List<Method> ownChatSounds(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (hasRawSoundSite(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    private static final String OWN_CHAT_STREAM = "Lapp/hushmessenger/extension/OwnChatSounds;->stream(II)I";
    private static final String OWN_CHAT_DELIVERED = "Lapp/hushmessenger/extension/OwnChatSounds;->delivered()V";
    private static final String LEGACY_STREAM = "Landroid/media/AudioAttributes$Builder;->setLegacyStreamType(I)Landroid/media/AudioAttributes$Builder;";
    private static final String MAP_PUT = "Ljava/util/Map;->put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";

    private static boolean callsRawSoundPlayer(Instruction i) {
        if (i.getOpcode() != Opcode.INVOKE_STATIC && i.getOpcode() != Opcode.INVOKE_STATIC_RANGE) return false;
        if (!(((ReferenceInstruction) i).getReference() instanceof MethodReference call) || !"Z".equals(call.getReturnType())) return false;
        return typeNames(call.getParameterTypes()).equals(List.of(call.getDefiningClass(), "F", "I", "I", "Z"));
    }

    /**
     * Mirrors preparedSoundSite in OwnChatSounds.kt for a stock build: an instance run()V with one call to a method of the
     * sound method's outline, whose id and stream registers fit in four bits, then one setLegacyStreamType on that stream
     * register, which nothing between the two writes.
     */
    static boolean preparedSoundSite(Method m) {
        if (!"run".equals(m.getName()) || !"V".equals(m.getReturnType()) || !m.getParameterTypes().isEmpty() ||
            AccessFlags.STATIC.isSet(m.getAccessFlags()) || m.getImplementation() == null) return false;
        var code = instructions(m);
        int call = -1, set = -1;
        for (int i = 0; i < code.size(); i++) {
            if (callsRawSoundPlayer(code.get(i))) {
                if (call >= 0) return false;
                call = i;
            }
            if (code.get(i).getOpcode() == Opcode.INVOKE_VIRTUAL && LEGACY_STREAM.equals(ref(code.get(i)))) {
                if (set >= 0) return false;
                set = i;
            }
            if (OWN_CHAT_STREAM.equals(ref(code.get(i)))) return false;
        }
        if (call < 0 || set < call) return false;
        var arguments = callArgs(code.get(call));
        if (arguments.size() != 5) return false;
        int id = arguments.get(2), stream = arguments.get(3);
        if (id > 15 || stream > 15 || id == stream) return false;
        var setArguments = callArgs(code.get(set));
        if (setArguments.size() != 2 || setArguments.get(1) != stream) return false;
        for (int i = call + 1; i < set; i++) if (writes(code.get(i), stream)) return false;
        return true;
    }

    /** own_chat_sounds_prepared: the sound player's one prepared sound. Mirrors findPreparedChatSounds. */
    static List<Method> preparedChatSounds(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (preparedSoundSite(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    private static String loaded(Instruction i) {
        return (i.getOpcode() == Opcode.CONST_STRING || i.getOpcode() == Opcode.CONST_STRING_JUMBO) &&
            ((ReferenceInstruction) i).getReference() instanceof StringReference sr ? sr.getString() : null;
    }

    /**
     * Mirrors deliveredSoundSite in OwnChatSounds.kt for a stock build: exactly one `const-string vA, "op"`, then
     * `const-string vB, "delivery_receipt_rendered"`, then `Map.put` on vA and vB.
     */
    static boolean deliveredSoundSite(Method m) {
        if (m.getImplementation() == null) return false;
        var code = instructions(m);
        int traces = 0;
        for (int at = 0; at + 2 < code.size(); at++) {
            if (OWN_CHAT_DELIVERED.equals(ref(code.get(at)))) return false;
            if (!"op".equals(loaded(code.get(at))) || !"delivery_receipt_rendered".equals(loaded(code.get(at + 1)))) continue;
            var put = code.get(at + 2);
            if (put.getOpcode() != Opcode.INVOKE_INTERFACE || !MAP_PUT.equals(ref(put))) continue;
            var arguments = callArgs(put);
            if (arguments.size() == 3 && arguments.get(1) == register(code.get(at)) && arguments.get(2) == register(code.get(at + 1))) traces++;
        }
        return traces == 1;
    }

    /** own_chat_sounds_delivered: the open chat's one delivery receipt trace. Mirrors findDeliveredChatSound. */
    static List<Method> deliveredChatSound(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (deliveredSoundSite(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    private static final String MARK_THREADS_PARAMS = "Lcom/facebook/messaging/service/model/MarkThreadsParams;";
    private static final String MARK_THREADS_RESULT = "Lcom/facebook/fbservice/service/OperationResult;";
    private static final String MARK_THREAD_KEY = "Lcom/facebook/messaging/model/threadkey/ThreadKey;";
    private static final Set<String> MARK_THREAD_SHAPES = Set.of(
        "(" + MARK_THREAD_KEY + "Ljava/lang/Long;Lkotlin/jvm/functions/Function1;)V",
        "(" + MARK_THREAD_KEY + "Lkotlin/jvm/functions/Function1;)V");

    /**
     * Mirrors isMarkThreadsHandler in MarkReadLocally.kt: a static method answering an OperationResult that casts the
     * mark_threads parcel and makes exactly two interface calls with a chat's key first, on one interface, one to mark
     * the chat read and one to mark it unread.
     */
    private static boolean isMarkThreadsHandler(Method m) {
        if (!AccessFlags.STATIC.isSet(m.getAccessFlags()) || !MARK_THREADS_RESULT.equals(m.getReturnType()) || m.getImplementation() == null) return false;
        boolean parcel = false;
        var owners = new HashSet<String>();
        var shapes = new ArrayList<String>();
        for (var i : instructions(m)) {
            if (!(i instanceof ReferenceInstruction referring)) continue;
            if (i.getOpcode() == Opcode.CHECK_CAST && referring.getReference() instanceof TypeReference type && MARK_THREADS_PARAMS.equals(type.getType())) parcel = true;
            if (i.getOpcode() != Opcode.INVOKE_INTERFACE && i.getOpcode() != Opcode.INVOKE_INTERFACE_RANGE) continue;
            if (!(referring.getReference() instanceof MethodReference call)) continue;
            var types = typeNames(call.getParameterTypes());
            if (types.isEmpty() || !MARK_THREAD_KEY.equals(types.get(0))) continue;
            owners.add(call.getDefiningClass());
            shapes.add("(" + String.join("", types) + ")" + call.getReturnType());
        }
        return parcel && shapes.size() == 2 && owners.size() == 1 && new HashSet<>(shapes).equals(MARK_THREAD_SHAPES);
    }

    /** mark_read_locally: the one mark_threads service handler. Mirrors findMarkReadLocally in MarkReadLocally.kt. */
    static List<Method> markReadLocally(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) if (isMarkThreadsHandler(method)) found.add(method);
        return found.size() == 1 ? found : List.of();
    }

    /**
     * quiet_chat_head_notice: the chat head tray manager's start, the only (FbUserSession, int)Integer method that loads
     * both "ChatHeadTrayNotificationManager" and "chat_head", makes an invoke-virtual startForeground(int, Notification...)
     * call, and has exactly one call returning a Notification with a move-result-object right after it. Mirrors
     * findQuietChatHeadNotice in QuietChatHeadNotice.kt.
     */
    static List<Method> quietChatHeadNotice(List<ClassDef> classes) {
        var shape = List.of("Lcom/facebook/auth/usersession/FbUserSession;", "I");
        var found = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (method.getImplementation() == null || !"Ljava/lang/Integer;".equals(method.getReturnType()) || !params(method).equals(shape)) continue;
            var code = instructions(method);
            boolean tag = false, key = false, start = false;
            int builds = 0;
            for (int at = 0; at < code.size(); at++) {
                var i = code.get(at);
                if (!(i instanceof ReferenceInstruction ri)) continue;
                if (ri.getReference() instanceof StringReference s) {
                    if ("ChatHeadTrayNotificationManager".equals(s.getString())) tag = true;
                    if ("chat_head".equals(s.getString())) key = true;
                } else if (ri.getReference() instanceof MethodReference target) {
                    var types = target.getParameterTypes();
                    if (i.getOpcode() == Opcode.INVOKE_VIRTUAL && "startForeground".equals(target.getName()) && types.size() >= 2 &&
                        "I".contentEquals(types.get(0)) && "Landroid/app/Notification;".contentEquals(types.get(1))) start = true;
                    if ("Landroid/app/Notification;".equals(target.getReturnType()) && at + 1 < code.size() &&
                        code.get(at + 1).getOpcode() == Opcode.MOVE_RESULT_OBJECT) builds++;
                }
            }
            if (tag && key && start && builds == 1) found.add(method);
        }
        return found.size() == 1 ? found : List.of();
    }

    static final String ACTIVE_CALL_CONTROLS = "Lcom/facebook/messaging/rtc/incall/impl/active/ActiveCallControls;";
    static final String CALL_HEADER_BUTTON = "Lcom/facebook/resources/ui/FbImageButton;";

    /** The call screen's header button field an iget-object reads, or null. Mirrors headerButtonField in HideCallInvite.kt. */
    private static FieldReference headerButtonField(Instruction instruction) {
        return instruction.getOpcode() == Opcode.IGET_OBJECT && instruction instanceof ReferenceInstruction ri
            && ri.getReference() instanceof FieldReference field && ACTIVE_CALL_CONTROLS.equals(field.getDefiningClass())
            && CALL_HEADER_BUTTON.equals(field.getType()) ? field : null;
    }

    private static boolean callOf(Instruction instruction, String id) {
        return instruction.getOpcode() == Opcode.INVOKE_VIRTUAL && instruction instanceof ReferenceInstruction ri && id.equals(ri.getReference().toString());
    }

    /** The header button flag read's index and register, or null. Mirrors callInviteSite in HideCallInvite.kt. */
    private static int[] callInviteSite(Method method) {
        if (!ACTIVE_CALL_CONTROLS.equals(method.getDefiningClass()) || AccessFlags.STATIC.isSet(method.getAccessFlags())
            || method.getImplementation() == null) return null;
        var code = instructions(method);
        var sites = new ArrayList<int[]>();
        for (int at = 0; at + 6 < code.size(); at++) {
            if (code.get(at).getOpcode() != Opcode.IGET_BOOLEAN) continue;
            int shown = ((TwoRegisterInstruction) code.get(at)).getRegisterA();
            var field = headerButtonField(code.get(at + 1));
            if (field == null) continue;
            int button = ((TwoRegisterInstruction) code.get(at + 1)).getRegisterA();
            if (code.get(at + 2).getOpcode() != Opcode.IF_EQZ || ((OneRegisterInstruction) code.get(at + 2)).getRegisterA() != button) continue;
            if (code.get(at + 3).getOpcode() != Opcode.IF_NEZ || ((OneRegisterInstruction) code.get(at + 3)).getRegisterA() != shown) continue;
            var gone = code.get(at + 4);
            if (!(gone.getOpcode() == Opcode.CONST_4 || gone.getOpcode() == Opcode.CONST_16 || gone.getOpcode() == Opcode.CONST)
                || ((NarrowLiteralInstruction) gone).getWideLiteral() != 8L) continue;
            if (!callOf(code.get(at + 5), "Landroid/view/View;->setVisibility(I)V")) continue;
            var call = (FiveRegisterInstruction) code.get(at + 5);
            if (call.getRegisterC() != button || call.getRegisterD() != ((OneRegisterInstruction) gone).getRegisterA()) continue;
            if (code.get(at + 6).getOpcode() != Opcode.IF_EQZ || ((OneRegisterInstruction) code.get(at + 6)).getRegisterA() != shown) continue;
            boolean icon = false;
            for (int read = 0; read < code.size() && !icon; read++) {
                if (!field.equals(headerButtonField(code.get(read)))) continue;
                int holder = ((TwoRegisterInstruction) code.get(read)).getRegisterA();
                for (int next = read + 1; next < Math.min(code.size(), read + 4); next++)
                    if (callOf(code.get(next), "Landroid/widget/ImageView;->setImageDrawable(Landroid/graphics/drawable/Drawable;)V")
                        && ((FiveRegisterInstruction) code.get(next)).getRegisterC() == holder) icon = true;
            }
            if (icon) sites.add(new int[] {at, shown});
        }
        return sites.size() == 1 ? sites.get(0) : null;
    }

    /** hide_call_invite: the call screen's render, where it reads whether to show the header button. Mirrors findHideCallInvite and validateHideCallInvite in HideCallInvite.kt. */
    static List<Method> hideCallInvite(List<ClassDef> classes) {
        var found = new ArrayList<Method>();
        for (var cls : classes) {
            if (!ACTIVE_CALL_CONTROLS.equals(cls.getType())) continue;
            for (var method : cls.getMethods()) if (callInviteSite(method) != null) found.add(method);
        }
        if (found.size() != 1) return List.of();
        var site = callInviteSite(found.get(0));
        return site[1] <= 15 && !Media.mediaTargets(found.get(0)).contains(site[0] + 1) ? found : List.of();
    }

    static final String CALL_AGAIN_ONE_TAP = "tap_one_to_one_call_in_thread_view";
    static final String CALL_AGAIN_ONE_HANDLER = "DefaultRtcAdminMsgActionHandler";
    static final String CALL_AGAIN_GROUP = "CALL_AGAIN";
    static final String CALL_AGAIN_GROUP_MISSING = "CTA not found";
    static final String CALL_AGAIN_LOG = "Lcom/facebook/messaging/model/messages/MessengerCallLogProperties;";
    static final int CALL_AGAIN_LOCALS = 6;

    /** A call bubble handler's tap: (View, object, object, object)V on an instance, with six registers of its own. Mirrors isCallAgainTap. */
    static boolean isCallAgainTap(Method m) {
        if (AccessFlags.STATIC.isSet(m.getAccessFlags()) || !"V".equals(m.getReturnType()) || m.getImplementation() == null) return false;
        var types = params(m);
        if (types.size() != 4 || !"Landroid/view/View;".equals(types.get(0))) return false;
        for (int i = 1; i < 4; i++) if (!types.get(i).startsWith("L")) return false;
        return m.getImplementation().getRegisterCount() - types.size() - 1 >= CALL_AGAIN_LOCALS;
    }

    /** Where the tap's video flag sits ("A05.A07" or "A01"), or null. Mirrors callAgainVideo in CallAgainButtons.kt. */
    static String callAgainVideo(Method m) {
        var code = instructions(m);
        String log = null;
        for (int at = 0; at < code.size(); at++) {
            var holder = code.get(at);
            if (holder.getOpcode() != Opcode.IGET_OBJECT) continue;
            var field = (FieldReference) ((ReferenceInstruction) holder).getReference();
            if (!field.getDefiningClass().equals(m.getDefiningClass())) continue;
            if (at + 1 < code.size()) {
                var next = code.get(at + 1);
                if (next.getOpcode() == Opcode.IGET_BOOLEAN
                    && ((TwoRegisterInstruction) next).getRegisterB() == ((TwoRegisterInstruction) holder).getRegisterA()) {
                    var flag = (FieldReference) ((ReferenceInstruction) next).getReference();
                    if (flag.getDefiningClass().equals(field.getType())) return field.getName() + "." + flag.getName();
                }
            }
            if (log == null && CALL_AGAIN_LOG.equals(field.getType())) log = field.getName();
        }
        return log;
    }

    /**
     * call_again_button: the one-to-one bubble's tap, then the group bubble's, only while one method has each one's shape
     * and nothing jumps onto either tap's first instruction. Mirrors findCallAgainButtons and validateCallAgain.
     */
    static List<Method> callAgainButtons(List<ClassDef> classes, Map<String, Map<Integer, String>> tables) {
        var oneToOne = new ArrayList<Method>();
        var group = new ArrayList<Method>();
        for (var cls : classes) for (var m : cls.getMethods()) {
            if (!isCallAgainTap(m) || callAgainVideo(m) == null) continue;
            var code = instructions(m);
            var named = new HashSet<String>(tableStrings(code, tables));
            for (var i : code) if (i instanceof ReferenceInstruction ri && ri.getReference() instanceof StringReference s) named.add(s.getString());
            if (named.contains(CALL_AGAIN_ONE_TAP) && named.contains(CALL_AGAIN_ONE_HANDLER)) oneToOne.add(m);
            if (named.contains(CALL_AGAIN_GROUP) && named.contains(CALL_AGAIN_GROUP_MISSING)) group.add(m);
        }
        if (oneToOne.size() != 1 || group.size() != 1) return List.of();
        if (Media.mediaTargets(oneToOne.get(0)).contains(0) || Media.mediaTargets(group.get(0)).contains(0)) return List.of();
        return List.of(oneToOne.get(0), group.get(0));
    }

    private static final String STATUS_VIEW_MODEL = "Lcom/facebook/presence/status/creation/composer/viewmodel/StatusComposerViewModel;";
    private static final Set<Opcode> STATUS_OBJECT_MOVES = Set.of(Opcode.MOVE_OBJECT, Opcode.MOVE_OBJECT_FROM16, Opcode.MOVE_OBJECT_16);

    private static List<Integer> statusArgs(Instruction i) {
        var out = new ArrayList<Integer>();
        if (i instanceof RegisterRangeInstruction r) for (int k = 0; k < r.getRegisterCount(); k++) out.add(r.getStartRegister() + k);
        else if (i instanceof FiveRegisterInstruction f) {
            int[] all = {f.getRegisterC(), f.getRegisterD(), f.getRegisterE(), f.getRegisterF(), f.getRegisterG()};
            for (int k = 0; k < f.getRegisterCount(); k++) out.add(all[k]);
        }
        return out;
    }

    /** Mirrors buildsWith in LongerStatus.kt: a constructor call on an object held in created that hands it register. */
    private static boolean statusBuildsWith(Instruction i, Set<Integer> created, int register) {
        if (i.getOpcode() != Opcode.INVOKE_DIRECT && i.getOpcode() != Opcode.INVOKE_DIRECT_RANGE) return false;
        if (!(i instanceof ReferenceInstruction r) || !(r.getReference() instanceof MethodReference m) || !"<init>".equals(m.getName())) return false;
        var args = statusArgs(i);
        return !args.isEmpty() && created.contains(args.get(0)) && args.subList(1, args.size()).contains(register);
    }

    /** Mirrors stateLimitAt in LongerStatus.kt: the view model's 60 going straight into the screen state it builds. */
    private static boolean isStateLimit(List<Instruction> code, int loadAt, Set<Integer> targets) {
        var load = code.get(loadAt);
        if (load.getOpcode() != Opcode.CONST_16 || ((NarrowLiteralInstruction) load).getNarrowLiteral() != 60) return false;
        int limit = ((OneRegisterInstruction) load).getRegisterA();
        var created = new HashSet<Integer>();
        for (int at = loadAt + 1; at < code.size(); at++) {
            var i = code.get(at);
            if (targets.contains(at) || i instanceof OffsetInstruction) return false;
            if (statusBuildsWith(i, created, limit)) return true;
            if (writes(i, limit)) return false;
            if (i.getOpcode() == Opcode.NEW_INSTANCE) {
                created.clear();
                created.add(((OneRegisterInstruction) i).getRegisterA());
            } else if (STATUS_OBJECT_MOVES.contains(i.getOpcode()) && created.contains(((TwoRegisterInstruction) i).getRegisterB())) {
                created.add(((TwoRegisterInstruction) i).getRegisterA());
            } else {
                created.removeIf(r -> writes(i, r));
            }
        }
        return false;
    }

    /** Mirrors boxLimitAt in LongerStatus.kt: an int field read the next two instructions build the text filter with. */
    private static boolean isBoxLimit(List<Instruction> code, int readAt, Set<Integer> targets) {
        var read = code.get(readAt);
        if (read.getOpcode() != Opcode.IGET || !(read instanceof ReferenceInstruction rr) || !(rr.getReference() instanceof FieldReference f)
            || !"I".equals(f.getType())) return false;
        int limit = ((OneRegisterInstruction) read).getRegisterA();
        int createAt = readAt + 1;
        if (createAt >= code.size() || targets.contains(createAt) || code.get(createAt).getOpcode() != Opcode.NEW_INSTANCE) return false;
        int created = ((OneRegisterInstruction) code.get(createAt)).getRegisterA();
        int buildAt = createAt + 1;
        while (buildAt < code.size() && STATUS_OBJECT_MOVES.contains(code.get(buildAt).getOpcode())) {
            int into = ((OneRegisterInstruction) code.get(buildAt)).getRegisterA();
            if (targets.contains(buildAt) || into == limit || into == created) return false;
            buildAt++;
        }
        if (buildAt >= code.size() || targets.contains(buildAt)) return false;
        var build = code.get(buildAt);
        if (!statusBuildsWith(build, Set.of(created), limit)) return false;
        var args = statusArgs(build);
        if (args.get(args.size() - 1) != limit) return false;
        var types = ((MethodReference) ((ReferenceInstruction) build).getReference()).getParameterTypes();
        return !types.isEmpty() && "I".contentEquals(types.get(types.size() - 1));
    }

    private static boolean loadsStatusTextBox(List<Instruction> code) {
        for (var i : code) if (i instanceof ReferenceInstruction r && r.getReference() instanceof StringReference s
            && "StatusBubbleActivityTextInput".equals(s.getString())) return true;
        return false;
    }

    /**
     * longer_status: the Status screen view model's methods that hand 60 to the screen state, and the one text box method
     * (it loads "StatusBubbleActivityTextInput") that builds its text filter from an int field, each with exactly one such
     * site, taken only together. Mirrors findLongerStatus in LongerStatus.kt.
     */
    static List<Method> longerStatus(List<ClassDef> classes) {
        var states = new ArrayList<Method>();
        var boxes = new ArrayList<Method>();
        for (var cls : classes) for (var method : cls.getMethods()) {
            if (method.getImplementation() == null) continue;
            boolean state = STATUS_VIEW_MODEL.equals(cls.getType());
            var code = instructions(method);
            if (!state && !loadsStatusTextBox(code)) continue;
            var targets = mediaTargets(method);
            int sites = 0;
            for (int at = 0; at < code.size(); at++) {
                if (state ? isStateLimit(code, at, targets) : isBoxLimit(code, at, targets)) sites++;
            }
            if (sites == 1) (state ? states : boxes).add(method);
        }
        if (states.isEmpty() || boxes.size() != 1) return List.of();
        var found = new ArrayList<Method>();
        // Class order, then method order, the way the Kotlin walk returns them.
        for (var cls : classes) for (var method : cls.getMethods()) if (states.contains(method) || boxes.contains(method)) found.add(method);
        return found;
    }

    static final String INSTANT_SEEN_WORKER = "Lcom/facebook/messaging/quicksnap/worker/viewersync/MsgrQuicksnapMarkSeenSyncWorker;";

    /**
     * InstantSeen.kt's instantSeenSite: in the Instants seen job, a static call answering a List, its result in vL,
     * `if-nez vL` onto the join, `sget-object vL` of the empty list, then the join. The first List.size() after the join
     * asks vL alone and nothing between writes it. Exactly one such join.
     */
    static boolean instantSeenSite(Method method) {
        if (!INSTANT_SEEN_WORKER.equals(method.getDefiningClass()) || !"Ljava/lang/Object;".equals(method.getReturnType()) ||
            method.getImplementation() == null) return false;
        var code = instructions(method);
        var targets = mediaTargets(method);
        int[] addresses = new int[code.size() + 1];
        for (int i = 0; i < code.size(); i++) addresses[i + 1] = addresses[i] + code.get(i).getCodeUnits();
        int sites = 0;
        for (int at = 4; at < code.size(); at++) {
            var made = code.get(at - 4);
            if ((made.getOpcode() != Opcode.INVOKE_STATIC && made.getOpcode() != Opcode.INVOKE_STATIC_RANGE) ||
                !(((ReferenceInstruction) made).getReference() instanceof MethodReference call) || !"Ljava/util/List;".equals(call.getReturnType())) continue;
            if (code.get(at - 3).getOpcode() != Opcode.MOVE_RESULT_OBJECT) continue;
            int list = register(code.get(at - 3));
            var test = code.get(at - 2);
            if (test.getOpcode() != Opcode.IF_NEZ || register(test) != list) continue;
            if (addresses[at - 2] + ((OffsetInstruction) test).getCodeOffset() != addresses[at] || !targets.contains(at)) continue;
            var empty = code.get(at - 1);
            if (empty.getOpcode() != Opcode.SGET_OBJECT || register(empty) != list) continue;
            int size = -1;
            for (int i = at; i < code.size() && size < 0; i++) if ("Ljava/util/List;->size()I".equals(ref(code.get(i)))) size = i;
            if (size < 0 || !callArgs(code.get(size)).equals(List.of(list))) continue;
            boolean written = false;
            for (int i = at; i < size; i++) if (writes(code.get(i), list)) written = true;
            if (!written) sites++;
        }
        return sites == 1;
    }

    /** instant_seen: the Instants seen job's one method that builds the id list. Mirrors findInstantSeen. */
    static List<Method> instantSeenJobs(List<ClassDef> classes) {
        var jobs = new ArrayList<Method>();
        for (var cls : classes) if (INSTANT_SEEN_WORKER.equals(cls.getType()))
            for (var method : cls.getMethods()) if (instantSeenSite(method)) jobs.add(method);
        return jobs.size() == 1 ? jobs : List.of();
    }
}
