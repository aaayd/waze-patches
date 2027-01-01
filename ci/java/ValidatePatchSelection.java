import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.reandroid.arsc.chunk.xml.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;

/** Inspect actual patched APKs, including independent selections and the full build. */
public class ValidatePatchSelection {
    static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    static ResXmlElement named(ResXmlElement parent, String tag, String name) {
        if (parent == null) return null;
        var elements = parent.getElements(tag);
        while (elements.hasNext()) {
            var element = (ResXmlElement) elements.next();
            if (name.equals(AndroidManifestBlock.getAndroidNameValue(element))) return element;
        }
        return null;
    }
    static Method method(Map<String, ClassDef> classes, String type, String name, String parameter) {
        for (var method : classes.get(type).getMethods())
            if (method.getName().equals(name) && method.getParameterTypes().size() == 1 &&
                    parameter.contentEquals(method.getParameterTypes().get(0))) return method;
        throw new AssertionError("Missing method " + type + name);
    }
    static boolean calls(Instruction instruction, String type, String name) {
        if (!(instruction instanceof ReferenceInstruction)) return false;
        var reference = ((ReferenceInstruction) instruction).getReference();
        return reference instanceof MethodReference && ((MethodReference) reference).getDefiningClass().equals(type)
            && ((MethodReference) reference).getName().equals(name);
    }
    static List<Method> methods(Map<String, ClassDef> classes) {
        List<Method> result = new ArrayList<>();
        for (var type : classes.values()) if (!type.getType().startsWith("Llocal/wazemaps/"))
            for (var method : type.getMethods()) if (method.getImplementation() != null) result.add(method);
        return result;
    }
    static Set<String> strings(Method method) {
        Set<String> result = new HashSet<>();
        if (method.getImplementation() != null) for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference() instanceof StringReference)
                result.add(((StringReference) ((ReferenceInstruction) instruction).getReference()).getString());
        }
        return result;
    }
    static String configType(Map<String, ClassDef> classes, String field) {
        for (var value : classes.get("Lcom/waze/config/ConfigValues;").getFields()) if (value.getName().equals(field)) return value.getType();
        throw new AssertionError("Config field missing: " + field);
    }
    static Method only(List<Method> methods, String label) {
        require(methods.size() == 1, label + " candidates: " + methods.size());
        return methods.get(0);
    }
    static boolean delegatesToAbstract(Method method, Map<String, ClassDef> classes) {
        for (var instruction : method.getImplementation().getInstructions()) if (instruction instanceof ReferenceInstruction) {
            var ref = ((ReferenceInstruction) instruction).getReference();
            if (ref instanceof MethodReference && ((MethodReference) ref).getDefiningClass().equals(method.getDefiningClass()))
                for (var target : classes.get(method.getDefiningClass()).getMethods())
                    if (target.equals(ref) && target.getReturnType().equals("Landroid/view/View;") && AccessFlags.ABSTRACT.isSet(target.getAccessFlags())) return true;
        }
        return false;
    }
    static Method methodWithoutArguments(Map<String, ClassDef> classes, String type, String name) {
        List<Method> candidates = new ArrayList<>();
        for (var method : classes.get(type).getMethods()) if (method.getName().equals(name) && method.getParameterTypes().isEmpty()) candidates.add(method);
        return only(candidates, type + name);
    }
    static List<MethodReference> methodCalls(Method method) {
        List<MethodReference> refs = new ArrayList<>();
        if (method.getImplementation() != null) for (var instruction : method.getImplementation().getInstructions())
            if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference() instanceof MethodReference)
                refs.add((MethodReference) ((ReferenceInstruction) instruction).getReference());
        return refs;
    }
    static boolean writesIntegerField(Method method) {
        for (var instruction : method.getImplementation().getInstructions()) if (instruction.getOpcode() == Opcode.IPUT) return true;
        return false;
    }
    static boolean inflates(Method method, Map<String, ClassDef> classes, Set<Method> seen) {
        if (!seen.add(method)) return false;
        for (var ref : methodCalls(method)) {
            if (ref.getDefiningClass().equals("Landroid/view/LayoutInflater;") && ref.getName().equals("inflate")) return true;
            if (ref.getDefiningClass().equals(method.getDefiningClass()))
                for (var target : classes.get(ref.getDefiningClass()).getMethods()) if (target.equals(ref) && inflates(target, classes, seen)) return true;
        }
        return false;
    }
    static void bindings(Map<String, ClassDef> classes, String extension, boolean context, boolean rows) {
        Set<String> actual = new HashSet<>();
        for (var type : classes.values()) if (type.getType().equals(extension) || type.getType().startsWith(extension.replace(";", "$")))
            for (var method : type.getMethods()) actual.addAll(strings(method));
        if (context) {
            Method prepare = only(methods(classes).stream().filter(m -> strings(m).contains("Resources extraction unnecessary")).toList(), "resource preparation");
            Method bridge = methodWithoutArguments(classes, extension, "application");
            List<MethodReference> prepareCalls = methodCalls(prepare);
            var firstCall = methodCalls(bridge).get(0);
            require(prepareCalls.contains(firstCall), "Application bridge does not use Waze's actual context provider");
            require(firstCall.getParameterTypes().isEmpty() || firstCall.getParameterTypes().toString().equals("[Ljava/lang/Class;]"), "Unsupported application bridge arguments");
            require(firstCall.getReturnType().startsWith("L"), "Application bridge must return an object");
            boolean returned = false;
            for (var instruction : bridge.getImplementation().getInstructions()) {
                if (instruction.getOpcode() == Opcode.RETURN_OBJECT) { returned = true; break; }
                if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference() instanceof MethodReference)
                    require(((ReferenceInstruction) instruction).getReference().equals(firstCall), "Application bridge uses an unverified method before returning");
            }
            require(returned, "Application bridge has no return");
        }
        if (rows) {
            List<Method> setters = new ArrayList<>();
            for (var method : classes.get("Lcom/waze/settings/tree/views/WazeSettingsView;").getMethods()) if (method.getImplementation() != null && (method.getReturnType().equals("V") || method.getReturnType().equals("Lcom/waze/settings/tree/views/WazeSettingsView;"))) {
                List<MethodReference> calls = new ArrayList<>();
                for (var instruction : method.getImplementation().getInstructions()) if (instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference() instanceof MethodReference)
                    calls.add((MethodReference) ((ReferenceInstruction) instruction).getReference());
                boolean text = method.getParameterTypes().toString().equals("[Ljava/lang/String;]") &&
                    ((calls.stream().filter(c -> c.getName().equals("setText") && c.getParameterTypes().toString().equals("[Ljava/lang/CharSequence;]")).count() == 1 && calls.stream().noneMatch(c -> Set.of("setVisibility", "getHint").contains(c.getName()))) || calls.stream().anyMatch(c -> c.getName().equals("getHint")));
                boolean style = method.getParameterTypes().toString().equals("[I]") && writesIntegerField(method) && inflates(method, classes, new HashSet<>());
                if (text || style) setters.add(method);
            }
            require(setters.size() == 3, "Settings setter structure changed");
            for (var setter : setters) require(actual.contains(setter.getName()), "Runtime settings method was not rebound: " + extension + setter.getName());
        }
    }
    static Method runtimeApi(Map<String, ClassDef> classes, String type, String name, String result, boolean isStatic, String... params) {
        ClassDef owner = classes.get(type);
        while (owner != null) {
            List<Method> matches = new ArrayList<>();
            for (var method : owner.getMethods()) if (method.getName().equals(name) &&
                    method.getReturnType().equals(result) && method.getParameterTypes().equals(List.of(params))) matches.add(method);
            if (!matches.isEmpty()) {
                var method = only(matches, "runtime " + type + "->" + name);
                require(AccessFlags.PUBLIC.isSet(method.getAccessFlags()) && AccessFlags.STATIC.isSet(method.getAccessFlags()) == isStatic,
                    "Runtime reflection access mismatch: " + method);
                return method;
            }
            owner = classes.get(owner.getSuperclass());
        }
        throw new AssertionError("Unresolved runtime reflection: " + type + "->" + name);
    }
    static List<Instruction> instructions(Method method) {
        List<Instruction> result = new ArrayList<>();
        method.getImplementation().getInstructions().forEach(result::add);
        return result;
    }
    /** Bridge to the dispatcher interface used since Waze 5.30.5.0. */
    static void dispatcherQueue(Map<String, ClassDef> classes, Method post, List<Instruction> code) {
        String nativeType = "Lcom/waze/NativeManager;";
        require(code.stream().map(Instruction::getOpcode).toList().equals(List.of(Opcode.SGET_OBJECT, Opcode.IF_EQZ, Opcode.INVOKE_VIRTUAL,
            Opcode.MOVE_RESULT_OBJECT, Opcode.CONST_WIDE_16, Opcode.INVOKE_INTERFACE, Opcode.CONST_4, Opcode.RETURN, Opcode.CONST_4, Opcode.RETURN)),
            "Unexpected dispatcher bridge");
        var field = (FieldReference) ((ReferenceInstruction) code.get(0)).getReference();
        require(field.getDefiningClass().equals(nativeType) && field.getType().equals(nativeType), "Queue receiver is not native singleton");
        int nullTarget = 0, unavailable = ((OffsetInstruction) code.get(1)).getCodeOffset() + code.get(0).getCodeUnits();
        for (int i = 0; i < 8; i++) nullTarget += code.get(i).getCodeUnits();
        int receiver = ((OneRegisterInstruction) code.get(0)).getRegisterA(), delay = ((OneRegisterInstruction) code.get(4)).getRegisterA();
        var getter = (FiveRegisterInstruction) code.get(2);
        var call = (FiveRegisterInstruction) code.get(5);
        require(unavailable == nullTarget && ((OneRegisterInstruction) code.get(1)).getRegisterA() == receiver &&
            getter.getRegisterCount() == 1 && getter.getRegisterC() == receiver && ((OneRegisterInstruction) code.get(3)).getRegisterA() == receiver &&
            ((WideLiteralInstruction) code.get(4)).getWideLiteral() == 0 && call.getRegisterCount() == 4 && call.getRegisterC() == receiver &&
            call.getRegisterD() == post.getImplementation().getRegisterCount() - 1 && call.getRegisterE() == delay && call.getRegisterF() == delay + 1 &&
            ((NarrowLiteralInstruction) code.get(6)).getNarrowLiteral() == 1 && ((NarrowLiteralInstruction) code.get(8)).getNarrowLiteral() == 0,
            "Dispatcher bridge changed receiver, runnable, delay or result");
        var target = (MethodReference) ((ReferenceInstruction) code.get(5)).getReference();
        require(((MethodReference) ((ReferenceInstruction) code.get(2)).getReference()).getReturnType().equals(target.getDefiningClass()), "Dispatcher getter type mismatch");
        int implementations = 0;
        for (var type : classes.values()) if (type.getInterfaces().contains(target.getDefiningClass())) for (var method : type.getMethods())
            if (method.getName().equals(target.getName()) && method.getParameterTypes().equals(target.getParameterTypes())) {
                boolean looper = false;
                for (var other : type.getMethods()) if (other.getName().equals("nativeMsgDispatcherNTV") && AccessFlags.NATIVE.isSet(other.getAccessFlags())) looper = true;
                require(looper && methodCalls(method).stream().anyMatch(ref -> ref.getName().equals("sendToTarget")), "Queue bridge targets the wrong dispatcher");
                implementations++;
            }
        require(implementations == 1, "Dispatcher implementations: " + implementations);
    }
    static void runtimeBindings(Map<String, ClassDef> classes, boolean ready, boolean config, boolean account) {
        String nativeType = "Lcom/waze/NativeManager;";
        var post = runtimeApi(classes, nativeType, "Post", "Z", true, "Ljava/lang/Runnable;");
        if (AccessFlags.SYNTHETIC.isSet(post.getAccessFlags())) {
            var code = instructions(post);
            if (code.size() == 3 && code.get(0).getOpcode() == Opcode.INVOKE_STATIC) {
                var call = (FiveRegisterInstruction) code.get(0);
                var ref = (MethodReference) ((ReferenceInstruction) call).getReference();
                require(ref.getDefiningClass().equals(nativeType) && !ref.getName().equals("Post") &&
                    call.getRegisterCount() == 1 && call.getRegisterC() == post.getImplementation().getRegisterCount() - 1 &&
                    code.get(1).getOpcode() == Opcode.MOVE_RESULT && code.get(2).getOpcode() == Opcode.RETURN &&
                    ((OneRegisterInstruction) code.get(1)).getRegisterA() == ((OneRegisterInstruction) code.get(2)).getRegisterA(),
                    "Queue alias changed the runnable or result");
                post = runtimeApi(classes, nativeType, ref.getName(), "Z", true, "Ljava/lang/Runnable;");
                code = instructions(post);
            }
            if (code.size() == 10) dispatcherQueue(classes, post, code);
            else {
            require(code.size() == 7 && code.get(0).getOpcode() == Opcode.SGET_OBJECT &&
                code.get(2).getOpcode() == Opcode.INVOKE_VIRTUAL, "Unexpected native enqueue bridge");
            var field = (FieldReference) ((ReferenceInstruction) code.get(0)).getReference();
            require(field.getDefiningClass().equals(nativeType) && field.getType().equals(nativeType), "Queue receiver is not native singleton");
            var ref = (MethodReference) ((ReferenceInstruction) code.get(2)).getReference();
            var target = runtimeApi(classes, nativeType, ref.getName(), "Z", false, "Ljava/lang/Runnable;");
            require(methodCalls(target).stream().anyMatch(call -> {
                var owner = classes.get(call.getDefiningClass());
                if (owner == null) return false;
                boolean dispatcher = false;
                for (var method : owner.getMethods()) if (method.getName().equals("nativeMsgDispatcherNTV") && AccessFlags.NATIVE.isSet(method.getAccessFlags())) dispatcher = true;
                return dispatcher && (call.getParameterTypes().equals(List.of("Ljava/lang/Runnable;")) ||
                    call.getParameterTypes().equals(List.of("Ljava/lang/Runnable;", "Ljava/lang/Runnable;", "J"))) && call.getReturnType().equals("Z");
            }) || (methodCalls(target).stream().anyMatch(call -> call.getDefiningClass().equals("Landroid/os/Message;") &&
                call.getName().equals("obtain") && call.getParameterTypes().equals(List.of("Landroid/os/Handler;", "I", "Ljava/lang/Object;"))) &&
                methodCalls(target).stream().anyMatch(call -> call.getDefiningClass().equals("Landroid/os/Message;") && call.getName().equals("sendToTarget"))),
                "Queue bridge targets the wrong dispatcher");
            // Execute the actual emitted bridge: null singleton, queue rejection and acceptance.
            for (boolean available : List.of(false, true)) for (boolean accepted : List.of(false, true)) {
                Object receiver = new Object(), runnable = new Object();
                Object[] registers = new Object[post.getImplementation().getRegisterCount()];
                registers[registers.length - 1] = runnable;
                Map<Integer, Integer> addresses = new HashMap<>();
                int address = 0;
                for (int i = 0; i < code.size(); i++) { addresses.put(address, i); address += code.get(i).getCodeUnits(); }
                int pc = 0, offset = 0, calls = 0; Object pending = null, returned = null;
                for (int steps = 0; steps < 12 && pc < code.size(); steps++) {
                    var instruction = code.get(pc);
                    switch (instruction.getOpcode()) {
                        case SGET_OBJECT -> registers[((OneRegisterInstruction) instruction).getRegisterA()] = available ? receiver : null;
                        case IF_EQZ -> {
                            if (registers[((OneRegisterInstruction) instruction).getRegisterA()] == null) {
                                offset += ((OffsetInstruction) instruction).getCodeOffset(); pc = addresses.get(offset); continue;
                            }
                        }
                        case INVOKE_VIRTUAL -> {
                            var call = (FiveRegisterInstruction) instruction;
                            require(registers[call.getRegisterC()] == receiver && registers[call.getRegisterD()] == runnable,
                                "Native queue bridge changed receiver or runnable");
                            pending = accepted ? 1 : 0; calls++;
                        }
                        case MOVE_RESULT -> registers[((OneRegisterInstruction) instruction).getRegisterA()] = pending;
                        case CONST_4 -> registers[((OneRegisterInstruction) instruction).getRegisterA()] = ((NarrowLiteralInstruction) instruction).getNarrowLiteral();
                        case RETURN -> { returned = registers[((OneRegisterInstruction) instruction).getRegisterA()]; pc = code.size(); continue; }
                        default -> throw new AssertionError("Unexpected enqueue opcode " + instruction.getOpcode());
                    }
                    offset += instruction.getCodeUnits(); pc++;
                }
                require(Objects.equals(returned, available && accepted ? 1 : 0) && calls == (available ? 1 : 0),
                    "Native queue bridge loses rejection/null behavior");
            }
            }
        }
        if (ready) {
            var getter = runtimeApi(classes, nativeType, "isAppStarted", "Z", true);
            if (AccessFlags.SYNTHETIC.isSet(getter.getAccessFlags())) {
                var field = ((ReferenceInstruction) instructions(getter).get(0)).getReference();
                boolean matched = false;
                for (var method : classes.get(nativeType).getMethods()) if (method.getImplementation() != null) {
                    var code = instructions(method);
                    for (int i = 1; i < code.size(); i++) if ((startupCall(code.get(i - 1), "AppInitNTV") ||
                        (i > 1 && startupCall(code.get(i - 2), "AppInitNTV") && code.get(i - 1).getOpcode() == Opcode.CONST_4 &&
                            ((NarrowLiteralInstruction) code.get(i - 1)).getNarrowLiteral() == 1)) &&
                        code.get(i).getOpcode() == Opcode.SPUT_BOOLEAN && ((ReferenceInstruction) code.get(i)).getReference().equals(field)) matched = true;
                }
                require(matched, "Readiness bridge reads a different startup flag");
            }
            runtimeApi(classes, nativeType, "getInstance", nativeType, true);
        }
        if (config) runtimeApi(classes, "Lcom/waze/ConfigManager;", "getInstance", "Lcom/waze/ConfigManager;", true);
        if (account) {
            String type = "Lcom/waze/mywaze/MyWazeNativeManager;";
            runtimeApi(classes, type, "getInstance", type, true);
            runtimeApi(classes, type, "isGuestUser", "Z", false);
            runtimeApi(classes, nativeType, "isLoggedInNTV", "Z", false);
        }
    }
    /** Waze 5.30.5.0 lower-cased the first letter of its startup JNI methods. */
    static boolean startupCall(Instruction instruction, String name) {
        return calls(instruction, "Lcom/waze/NativeManager;", name) ||
            calls(instruction, "Lcom/waze/NativeManager;", Character.toLowerCase(name.charAt(0)) + name.substring(1));
    }
    static void musicHooks(Map<String, ClassDef> classes, boolean music) {
        String type = "Llocal/wazemaps/music/PatchedYouTubeMusic;";
        require(classes.containsKey(type) == music, "YouTube Music extension selection mismatch");
        var refresh = only(methods(classes).stream().filter(m -> AccessFlags.STATIC.isSet(m.getAccessFlags()) && m.getParameterTypes().isEmpty() &&
            m.getReturnType().equals("V") && strings(m).stream().anyMatch(s -> s.startsWith("updateAppList:"))).toList(), "audio partner refresh");
        var icon = only(methods(classes).stream().filter(m -> m.getDefiningClass().equals(refresh.getDefiningClass()) &&
            AccessFlags.STATIC.isSet(m.getAccessFlags()) && m.getReturnType().equals("Ljava/lang/String;") &&
            m.getParameterTypes().toString().equals("[Landroid/content/res/Resources;, Ljava/lang/String;]") &&
            strings(m).stream().anyMatch(s -> s.contains(".png"))).toList(), "audio partner icon URL");
        List<Instruction> code = new ArrayList<>();
        refresh.getImplementation().getInstructions().forEach(code::add);
        int hooks = 0;
        for (int i = 0; i < code.size(); i++) if (calls(code.get(i), type, "onConfigurationLoaded")) {
            require(i >= 2 && code.get(i - 1).getOpcode() == Opcode.MOVE_RESULT_OBJECT && code.get(i) instanceof RegisterRangeInstruction &&
                ((RegisterRangeInstruction) code.get(i)).getStartRegister() == ((OneRegisterInstruction) code.get(i - 1)).getRegisterA(),
                "YouTube Music hook must receive the freshly loaded partner configuration");
            var load = (MethodReference) ((ReferenceInstruction) code.get(i - 2)).getReference();
            require(load.getReturnType().equals(refresh.getDefiningClass()) && (load.getDefiningClass().equals("Lcom/waze/NativeManager;") ||
                (code.get(i - 2).getOpcode() == Opcode.INVOKE_STATIC && load.getParameterTypes().equals(List.of("Lcom/waze/jni/protos/SdkConfigurationProto;")))),
                "YouTube Music hook does not follow the native partner configuration load");
            hooks++;
        }
        var first = icon.getImplementation().getInstructions().iterator().next();
        boolean iconHook = calls(first, type, "iconPackage");
        require(hooks == (music ? 1 : 0) && iconHook == music, "YouTube Music hook selection mismatch");
        if (music) require(first instanceof RegisterRangeInstruction &&
            ((RegisterRangeInstruction) first).getStartRegister() == icon.getImplementation().getRegisterCount() - 1,
            "YouTube Music icon hook does not receive the package name");
    }
    /** The cluster map must ignore the server flag and build both alert options without the route restriction. */
    static void clusterHooks(Map<String, ClassDef> classes, boolean cluster) {
        List<Method> helpers = methods(classes).stream().filter(m -> m.getName().startsWith("morpheCluster")).toList();
        require(helpers.size() == (cluster ? 2 : 0), "Cluster icon selection mismatch: " + helpers);
        if (!cluster) return;
        String owner = helpers.get(0).getDefiningClass();
        Set<String> optionTypes = new HashSet<>();
        for (var helper : helpers) {
            require(helper.getDefiningClass().equals(owner), "Cluster icon helpers are split across classes");
            List<Instruction> code = new ArrayList<>();
            helper.getImplementation().getInstructions().forEach(code::add);
            require(code.size() == 4 && code.get(1) instanceof NarrowLiteralInstruction zero && zero.getNarrowLiteral() == 0 &&
                code.get(2) instanceof FiveRegisterInstruction call && calls(code.get(2), helper.getReturnType(), "<init>") &&
                call.getRegisterD() == ((OneRegisterInstruction) code.get(1)).getRegisterA() &&
                (call.getRegisterCount() == 2 || call.getRegisterE() == helper.getImplementation().getRegisterCount() - 1),
                "Cluster icon helper keeps the route restriction: " + helper);
            optionTypes.add(helper.getReturnType());
        }
        var builder = only(methods(classes).stream().filter(m -> m.getDefiningClass().equals(owner) &&
            methodCalls(m).stream().anyMatch(ref -> ref.getName().startsWith("morpheCluster"))).toList(), "cluster map builder");
        List<Instruction> code = new ArrayList<>();
        builder.getImplementation().getInstructions().forEach(code::add);
        String flagOwner = null, flagName = null;
        for (var method : methods(classes)) if (!method.getName().equals("<clinit>") && method.getReturnType().equals("Z"))
            for (var instruction : method.getImplementation().getInstructions())
                if (instruction instanceof ReferenceInstruction read && read.getReference() instanceof FieldReference field &&
                        field.getName().equals("CONFIG_VALUE_CAR_LIB_INSTRUMENT_CLUSTER_ALERTS_ENABLED")) {
                    flagOwner = method.getDefiningClass(); flagName = method.getName();
                }
        Set<String> flagOwners = new HashSet<>(classes.get(flagOwner).getInterfaces());
        flagOwners.add(flagOwner);
        int options = 0, flags = 0;
        for (int i = 0; i < code.size(); i++) {
            if (!(code.get(i) instanceof ReferenceInstruction instruction) || !(instruction.getReference() instanceof MethodReference ref)) continue;
            require(!(ref.getName().equals("<init>") && optionTypes.contains(ref.getDefiningClass())), "Cluster map still builds a route-only option");
            if (ref.getName().startsWith("morpheCluster")) {
                require(code.get(i + 1).getOpcode() == Opcode.MOVE_RESULT_OBJECT, "Cluster option is not stored");
                options++;
            } else if (flagOwners.contains(ref.getDefiningClass()) && ref.getName().equals(flagName) && ref.getReturnType().equals("Z")) {
                int register = ((OneRegisterInstruction) code.get(i + 1)).getRegisterA();
                require(code.get(i + 2) instanceof NarrowLiteralInstruction one && one.getNarrowLiteral() == 1 &&
                    ((OneRegisterInstruction) code.get(i + 2)).getRegisterA() == register &&
                    ((OneRegisterInstruction) code.get(i + 3)).getRegisterA() == register, "Cluster flag is still server controlled");
                flags++;
            }
        }
        require(options == 2 && flags == 2, "Cluster icon hooks: options=" + options + ", flags=" + flags);
    }

    /** Cluster alert cards: the screen, template, alert and car callback hooks, each at its proven position. */
    static void cardHooks(Map<String, ClassDef> classes, boolean cards, boolean rejected) {
        String type = "Llocal/wazemaps/cluster/ClusterAlerts;", settings = "Llocal/wazemaps/cluster/ClusterAlertSettings;";
        String screen = "Landroidx/car/app/Screen;", manager = "Landroidx/car/app/AppManager;";
        // A forced build of an unsupported version merges the extension before the patch rejects it; it must stay unreachable.
        require(rejected || (classes.containsKey(type) == cards && classes.containsKey(settings) == cards), "Cluster alert extension selection mismatch");
        Map<String, Integer> hooks = new HashMap<>();
        for (var method : methods(classes)) {
            var code = instructions(method);
            for (int i = 0; i < code.size(); i++) for (String name : List.of("attach", "template", "shown", "dismissed", "closed", "navigation", "started", "ended")) {
                if (!calls(code.get(i), type, name)) continue;
                hooks.merge(name, 1, Integer::sum);
                String owner = method.getDefiningClass();
                int self = method.getImplementation().getRegisterCount() - method.getParameterTypes().size() - 1;
                switch (name) {
                    case "attach" -> require(method.getName().equals("<init>") && strings(method).contains("ClusterMapScreen") && i > 0 &&
                        calls(code.get(i - 1), classes.get(owner).getSuperclass(), "<init>") &&
                        ((RegisterRangeInstruction) code.get(i)).getStartRegister() == (code.get(i - 1) instanceof RegisterRangeInstruction range
                            ? range.getStartRegister() : ((FiveRegisterInstruction) code.get(i - 1)).getRegisterC()),
                        "Cluster screen hook does not follow its super constructor with the new screen");
                    case "template" -> {
                        require(owner.equals(screen) && method.getReturnType().equals("Landroidx/car/app/model/TemplateWrapper;") && i >= 2 &&
                            calls(code.get(i - 2), screen, "onGetTemplate") && code.get(i - 1).getOpcode() == Opcode.MOVE_RESULT_OBJECT &&
                            code.get(i + 1).getOpcode() == Opcode.MOVE_RESULT_OBJECT, "Cluster template hook is not on the screen's template");
                        var call = (FiveRegisterInstruction) code.get(i);
                        int template = ((OneRegisterInstruction) code.get(i - 1)).getRegisterA();
                        require(call.getRegisterCount() == 2 && call.getRegisterC() == self && call.getRegisterD() == template &&
                            ((OneRegisterInstruction) code.get(i + 1)).getRegisterA() == template, "Cluster template hook changed the screen or template register");
                    }
                    case "navigation", "started", "ended" -> {
                        String call = name.equals("navigation") ? "setNavigationManagerCallback" : name.equals("started") ? "navigationStarted" : "navigationEnded";
                        var range = (RegisterRangeInstruction) code.get(i);
                        require(owner.equals("Landroidx/car/app/navigation/NavigationManager;") && method.getName().equals(call) && i == 0 &&
                            range.getStartRegister() == self && range.getRegisterCount() == 1, "Cluster navigation hook is not at the entry of its car library call: " + method);
                    }
                    default -> {
                        boolean alert = name.equals("shown") ? owner.equals(manager) && method.getName().equals("showAlert")
                            : name.equals("dismissed") ? owner.equals(manager) && method.getName().equals("dismissAlert")
                            : owner.equals("Landroidx/car/app/model/AlertCallbackDelegateImpl$AlertCallbackStub;") &&
                                Set.of("onAlertCancelled", "onAlertDismissed").contains(method.getName());
                        var range = (RegisterRangeInstruction) code.get(i);
                        require(alert && i == 0 && range.getStartRegister() == self && range.getRegisterCount() == (name.equals("closed") ? 1 : 2),
                            "Cluster alert hook is not at the entry of its car library call: " + method);
                    }
                }
            }
        }
        // The callback can be registered through more than one overload; every one of them is hooked.
        Integer registered = hooks.remove("navigation");
        require(cards ? registered != null && registered >= 1 : registered == null, "Cluster navigation registration hooks: " + registered);
        require(hooks.equals(cards ? Map.of("attach", 1, "template", 1, "shown", 1, "dismissed", 1, "closed", 2, "started", 1, "ended", 1) : Map.of()),
            "Cluster alert hook selection mismatch: " + hooks);
    }

    public static void main(String[] args) throws Exception {
        File apk = new File(args[0]);
        boolean themes = Boolean.parseBoolean(args[1]), icons = Boolean.parseBoolean(args[2]), auto = Boolean.parseBoolean(args[3]), alerts = Boolean.parseBoolean(args[4]);
        boolean camera = Boolean.parseBoolean(args[5]), music = Boolean.parseBoolean(args[6]), cluster = Boolean.parseBoolean(args[7]), cards = Boolean.parseBoolean(args[8]);
        boolean cardsRejected = args[8].equals("unsupported");
        int originalCode = Integer.parseInt(args[9]);
        String prefix = "Llocal/wazemaps/themes/";
        Map<String, ClassDef> classes = new HashMap<>();
        var dex = DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        for (var entry : dex.getDexEntryNames()) for (var type : dex.getEntry(entry).getDexFile().getClasses())
            require(classes.put(type.getType(), type) == null, "Duplicate class " + type.getType());
        require(classes.containsKey(prefix + "ThemeSelector;") == themes, "Theme class selection");
        require(classes.containsKey(prefix + "IconPack;") == icons, "Icon class selection");
        String badgeType = "Llocal/wazemaps/badges/BadgeSelector;";
        int badgeHooks = 0;
        for (var method : methods(classes)) {
            boolean resumed = false;
            int activity = method.getImplementation().getRegisterCount() - 1;
            for (var instruction : method.getImplementation().getInstructions()) {
                if ((instruction.getOpcode() == Opcode.INVOKE_SUPER || instruction.getOpcode() == Opcode.INVOKE_SUPER_RANGE) &&
                        ((MethodReference) ((ReferenceInstruction) instruction).getReference()).getName().equals("onResume")) resumed = true;
                if (calls(instruction, badgeType, "install")) {
                    require(method.getName().equals("onResume") && method.getParameterTypes().isEmpty() && resumed,
                        "Badge controls must be installed after superclass resume");
                    require(instruction instanceof RegisterRangeInstruction && ((RegisterRangeInstruction) instruction).getStartRegister() == activity,
                        "Badge hook must receive the Activity");
                    badgeHooks++;
                }
                if (resumed && instruction.getOpcode().setsRegister() && instruction instanceof OneRegisterInstruction &&
                        ((OneRegisterInstruction) instruction).getRegisterA() == activity) resumed = false;
            }
        }
        require(badgeHooks == (classes.containsKey(badgeType) ? 1 : 0), "Badge lifecycle hook selection");
        for (String name : List.of("CompanionInstaller", "CompanionSetupActivity", "CompanionApkProvider", "AndroidAutoSettings"))
            require(classes.containsKey(prefix + name + ";") == auto, "Android Auto class selection: " + name);
        var launch = method(classes, "Lcom/waze/MainActivity;", "onCreate", "Landroid/os/Bundle;");
        int attach = 0, index = 0;
        for (var instruction : launch.getImplementation().getInstructions()) {
            if (calls(instruction, prefix + "CompanionInstaller;", "attach")) {
                require(index == 0 && instruction instanceof RegisterRangeInstruction, "Startup hook must use Activity at entry");
                var range = (RegisterRangeInstruction) instruction;
                require(range.getRegisterCount() == 1 && range.getStartRegister() == launch.getImplementation().getRegisterCount() - 2,
                    "Startup hook does not use p0");
                attach++;
            }
            index++;
        }
        require(attach == (auto ? 1 : 0), "Unexpected startup hook count");
        if (themes || icons) {
            var prepare = only(methods(classes).stream().filter(m -> strings(m).contains("Resources extraction unnecessary")).toList(), "resource preparation");
            var reset = only(methods(classes).stream().filter(m -> m.getDefiningClass().equals(prepare.getDefiningClass()) &&
                m.getParameterTypes().isEmpty() && m.getReturnType().equals("V") && strings(m).contains("version") &&
                methodCalls(m).stream().anyMatch(c -> c.getDefiningClass().equals("Ljava/io/File;") && c.getName().equals("delete"))).toList(), "resource reset");
            for (var hook : List.of(prepare, reset)) {
                var instructions = new ArrayList<Instruction>(); hook.getImplementation().getInstructions().forEach(instructions::add);
                int count = (themes ? 1 : 0) + (icons ? 1 : 0);
                for (int i=0;i<instructions.size();i++) if (instructions.get(i).getOpcode() == Opcode.RETURN_VOID) {
                    require(i >= count, "Unhooked resource completion");
                    var previous = instructions.subList(i-count,i);
                    require(previous.stream().anyMatch(ins -> calls(ins, prefix+"ThemeSelector;", "prepare")) == themes, "Theme completion hook missing");
                    require(previous.stream().anyMatch(ins -> calls(ins, prefix+"IconPack;", "prepare")) == icons, "Icon completion hook missing");
                }
            }
        }
        if (icons) {
            var loader = only(methods(classes).stream().filter(m -> methodCalls(m).stream().anyMatch(c ->
                c.getDefiningClass().equals(prefix+"IconPack;") && c.getName().equals("open"))).toList(), "icon stream hook");
            require(loader.getParameterTypes().toString().equals("[Ljava/lang/String;]"), "Wrong icon filename signature");
            var first = loader.getImplementation().getInstructions().iterator().next();
            require(first instanceof RegisterRangeInstruction && calls(first,prefix+"IconPack;","open") &&
                ((RegisterRangeInstruction)first).getStartRegister() == loader.getImplementation().getRegisterCount()-1,
                "Icon hook does not receive filename at method entry");
        }
        var render = only(methods(classes).stream().filter(m -> m.getReturnType().equals("Landroid/view/View;") &&
            m.getParameterTypes().size() == 1 && strings(m).contains("page") && delegatesToAbstract(m, classes)).toList(), "settings renderer");
        int exits = 0, themeRows = 0, iconRows = 0, autoRows = 0, alertRows = 0, cardRows = 0;
        for (var instruction : render.getImplementation().getInstructions()) {
            if (instruction.getOpcode() == Opcode.RETURN_OBJECT) exits++;
            if (calls(instruction, prefix + "ThemeSelector;", "decorate")) themeRows++;
            if (calls(instruction, prefix + "IconPack;", "decorate")) iconRows++;
            if (calls(instruction, prefix + "AndroidAutoSettings;", "decorate")) autoRows++;
            if (calls(instruction, "Llocal/wazemaps/alerts/AlertDistance;", "decorate")) alertRows++;
            if (calls(instruction, "Llocal/wazemaps/cluster/ClusterAlertSettings;", "decorate")) cardRows++;
        }
        require(exits > 0 && themeRows == (themes ? exits : 0) && iconRows == (icons ? exits : 0) && autoRows == (auto ? exits : 0) && alertRows == (alerts ? exits : 0) && cardRows == (cards ? exits : 0), "Settings hook selection mismatch");
        String alertType = "Llocal/wazemaps/alerts/AlertDistance;";
        require(classes.containsKey(alertType) == alerts, "Alert extension selection mismatch");
        for (String[] feature : new String[][] {
                {alertType, configType(classes, "CONFIG_VALUE_ANDROID_AUTO_HEADS_UP_DISTANCE"), String.valueOf(alerts)},
                {"Llocal/wazemaps/alerts/CameraSound;", configType(classes, "CONFIG_VALUE_ALERTS_PLAY_SPEED_CAMERA_SOUND_BELOW_SPEED_LIMIT"), String.valueOf(camera)}}) {
            boolean enabled = Boolean.parseBoolean(feature[2]);
            require(classes.containsKey(feature[0]) == enabled, "Config extension selection mismatch: " + feature[0]);
            int getterHooks = 0, startupHooks = 0, syncHooks = 0;
            for (var method : classes.get(feature[1]).getMethods()) if (method.getImplementation() != null) {
                for (var instruction : method.getImplementation().getInstructions())
                    if (calls(instruction, feature[0], "override")) getterHooks++;
            }
            for (var method : classes.get("Lcom/waze/NativeManager;").getMethods()) if (methodCalls(method).stream().anyMatch(ref -> ref.getDefiningClass().equals("Lcom/waze/NativeManager;") && ref.getName().equalsIgnoreCase("AppInitNTV"))) {
                boolean ready = false, appStart = false, afterInit = false;
                for (var instruction : method.getImplementation().getInstructions()) {
                    if (instruction.getOpcode() == Opcode.SPUT_BOOLEAN) {
                        var field = (FieldReference) ((ReferenceInstruction) instruction).getReference();
                        if (afterInit && field.getDefiningClass().equals("Lcom/waze/NativeManager;") && field.getType().equals("Z")) ready = true;
                    }
                    afterInit = startupCall(instruction, "AppInitNTV") ||
                        (afterInit && instruction.getOpcode() == Opcode.CONST_4 && ((NarrowLiteralInstruction) instruction).getNarrowLiteral() == 1);
                    if (startupCall(instruction, "AppStartNTV")) appStart = true;
                    if (calls(instruction, feature[0], "applySaved")) {
                        require(ready && !appStart, "Config hook must follow native ready and precede app start");
                        startupHooks++;
                    }
                }
            }
            Set<String> configOwners = new HashSet<>();
            var configOwner = classes.get("Lcom/waze/ConfigManager;");
            while (configOwner != null) { configOwners.add(configOwner.getType()); configOwner = classes.get(configOwner.getSuperclass()); }
            for (var method : methods(classes)) if (configOwners.contains(method.getDefiningClass()) &&
                    Set.of("onConfigSyncedFromServerJNI", "onConfigSyncedJNI").contains(method.getName())) {
                for (var instruction : method.getImplementation().getInstructions())
                    if (calls(instruction, feature[0], "scheduleApply")) syncHooks++;
            }
            require(getterHooks == (enabled ? 1 : 0) && startupHooks == (enabled ? 1 : 0) && syncHooks == (enabled ? 1 : 0), "Config hook selection mismatch: " + feature[0]);
            if (enabled) {
                Set<String> literals = new HashSet<>();
                for (var type : classes.values()) if (type.getType().equals(feature[0]) || type.getType().startsWith(feature[0].replace(";", "$")))
                    for (var method : type.getMethods()) literals.addAll(strings(method));
                String nativeGetter = feature[0].equals(alertType) ? "getConfigValueLongNTV" : "getConfigValueBoolNTV";
                int bindings = 0;
                for (var method : classes.get("Lcom/waze/ConfigManager;").getMethods()) if (method.getImplementation() != null &&
                        method.getParameterTypes().toString().equals("[" + feature[1] + "]")) {
                    List<Instruction> instructions = new ArrayList<>();
                    method.getImplementation().getInstructions().forEach(instructions::add);
                    for (int i = 2; i < instructions.size(); i++) if (calls(instructions.get(i), "Lcom/waze/ConfigManager;", nativeGetter)) {
                        var id = (MethodReference) ((ReferenceInstruction) instructions.get(i - 2)).getReference();
                        require(literals.contains(id.getName()), "Config identifier reflection was not rebound: " + feature[0]);
                        bindings++;
                    }
                }
                require(bindings == 1, "Expected one native config identifier binding");
            }
        }
        musicHooks(classes, music);
        clusterHooks(classes, cluster);
        cardHooks(classes, cards, cardsRejected);
        if (themes || icons || alerts || camera || auto) runtimeBindings(classes, alerts || camera || auto, alerts || camera, auto);
        if (themes) bindings(classes, prefix + "ThemeSelector;", true, true);
        if (icons) bindings(classes, prefix + "IconPack;", true, true);
        if (alerts) bindings(classes, alertType, true, true);
        if (auto) bindings(classes, prefix + "AndroidAutoSettings;", false, true);
        if (cards) bindings(classes, "Llocal/wazemaps/cluster/ClusterAlertSettings;", false, true);
        try (var zip = new ZipFile(apk)) {
            var asset = zip.getEntry("assets/morphe/installer/waze-aa-installer.apk");
            require((asset != null) == auto, "Installer asset selection mismatch");
            if (auto) {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(zip.getInputStream(asset).readAllBytes());
                require(HexFormat.of().formatHex(hash).equals("e5d442454418efd4ff438b3ed3f6bfa5a3aee78f52616625cb25ce0ec8855b48"), "Installer checksum mismatch");
            }
            require((zip.getEntry("assets/morphe/iconpacks/paths.txt") != null) == icons, "Icon pack asset selection mismatch");
            if (icons) {
                require(zip.getEntry("assets/morphe/compatibility/icon-pack.txt") != null, "Icon compatibility report missing");
                require(zip.getEntry("assets/morphe/iconpacks/fallback-paths.txt") != null, "Stock fallback manifest missing");
                String paths = new String(zip.getInputStream(zip.getEntry("assets/morphe/iconpacks/paths.txt")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                for (String path : paths.split("\\n")) {
                    var stock = zip.getEntry("assets/res/skins/default/"+path);
                    var custom = zip.getEntry("assets/morphe/iconpacks/google_maps/"+path);
                    require(stock != null && custom != null, "Manifest includes unavailable icon: "+path);
                    var originalImage = javax.imageio.ImageIO.read(zip.getInputStream(stock));
                    var customImage = javax.imageio.ImageIO.read(zip.getInputStream(custom));
                    require(originalImage != null && customImage != null && originalImage.getWidth() == customImage.getWidth() &&
                        originalImage.getHeight() == customImage.getHeight(), "Manifest includes incompatible icon: "+path);
                }
            }
            require((zip.getEntry("assets/morphe/themes/oled/skin_values.day.lua") != null) == themes, "Theme asset selection mismatch");
            var manifest = AndroidManifestBlock.load(zip.getInputStream(zip.getEntry("AndroidManifest.xml")));
            require(manifest.getVersionCode() == Math.max(1030752, originalCode + 20), "Manifest version edits did not compose");
            require(manifest.getUsesPermissions().contains("android.permission.REQUEST_INSTALL_PACKAGES") == auto, "Install permission selection mismatch");
            for (String[] component : new String[][] {{"activity", "CompanionSetupActivity"}, {"provider", "CompanionApkProvider"}}) {
                var element = named(manifest.getApplicationElement(), component[0], "local.wazemaps.themes." + component[1]);
                require((element != null) == auto, "Manifest component selection: " + component[1]);
                if (auto) require(element.searchAttributeByResourceId(0x01010010).getData() == 0, "Companion component is exported");
            }
            var query = named(manifest.getManifestElement().getElement("queries"), "package", "local.waze.aainstaller");
            require((query != null) == auto, "Companion query selection mismatch");
        }
        System.out.println("PASS actual APK: themes=" + themes + ", icons=" + icons + ", Android Auto=" + auto + ", alerts=" + alerts + ", camera sound=" + camera + ", YouTube Music=" + music + ", cluster icons=" + cluster + ", cluster alerts=" + cards + "; isolated classes, assets, permissions, components, startup and settings hooks");
    }
}
