package dev.haruhikage.core.internal.mac;

import java.lang.foreign.AddressLayout;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Objective-C runtime and framework bindings for the macOS backend. This class is the
 * only place in the module that touches raw native handles. Downcalls are built with
 * fixed signatures (the non-variadic calling convention), which matches what every
 * concrete ObjC method implementation expects.
 */
public final class Objc {

    public static final Linker LINKER = Linker.nativeLinker();
    public static final AddressLayout ADDRESS = ValueLayout.ADDRESS;

    /** NSRect: four doubles (an HFA on arm64, passed by value). */
    public static final MemoryLayout NSRECT = MemoryLayout.structLayout(
            ValueLayout.JAVA_DOUBLE.withName("x"),
            ValueLayout.JAVA_DOUBLE.withName("y"),
            ValueLayout.JAVA_DOUBLE.withName("width"),
            ValueLayout.JAVA_DOUBLE.withName("height"));

    public static final int NS_UTF8StringEncoding = 4;
    public static final long NS_WINDOW_STYLE_TITLED_RESIZABLE_CLOSABLE_MINIATURIZABLE = 15L;
    public static final long NS_BACKING_STORE_BUFFERED = 2L;
    public static final long NS_APPLICATION_ACTIVATION_POLICY_REGULAR = 0L;
    public static final long NS_EVENT_TYPE_APPLICATION_DEFINED = 15L;
    public static final int WAKE_EVENT_SUBTYPE = 0x6d;
    public static final long APPLE_EVENT_CLASS = 0x61657674L; // 'aevt'
    public static final long APPLE_EVENT_QUIT = 0x71756974L;  // 'quit'

    private static final Arena LIBRARY_ARENA = Arena.global();
    private static final ConcurrentHashMap<SymbolKey, MethodHandle> DOWNCALLS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, MemorySegment> CLASSES = new ConcurrentHashMap<>();

    private record SymbolKey(MemorySegment address, FunctionDescriptor descriptor) {}

    private static volatile SymbolLookup libObjc;
    private static volatile SymbolLookup libCf;
    private static volatile SymbolLookup libSystem;
    private static volatile MemorySegment msgSend;
    private static volatile MemorySegment poolPush;
    private static volatile MemorySegment poolPop;
    private static volatile MemorySegment mainThreadNp;

    private Objc() {}

    /** Loads libSystem and resolves pthread_main_np. No AppKit/WebKit initialization. */
    public static void loadMainThreadCheck() {
        if (mainThreadNp != null) {
            return;
        }
        synchronized (Objc.class) {
            if (mainThreadNp == null) {
                libSystem = SymbolLookup.libraryLookup("/usr/lib/libSystem.B.dylib", LIBRARY_ARENA);
                mainThreadNp = libSystem.find("pthread_main_np")
                        .orElseThrow(() -> new LinkageError("pthread_main_np not found"));
            }
        }
    }

    /** Whether the calling thread is the process's first thread (Thread 0). */
    public static boolean isMainThreadProcess() {
        loadMainThreadCheck();
        try {
            return (int) LINKER.downcallHandle(mainThreadNp, FunctionDescriptor.of(ValueLayout.JAVA_INT)).invoke() == 1;
        } catch (Throwable t) {
            throw new IllegalStateException("pthread_main_np call failed", t);
        }
    }

    /**
     * Loads the frameworks used by the backend. Library handles live for the whole
     * process: {@code signal()} must work from any thread, and a confined arena would
     * bind the symbol lookups to the UI main thread.
     */
    public static void loadLibraries() {
        if (libObjc != null) {
            return;
        }
        synchronized (Objc.class) {
            if (libObjc != null) {
                return;
            }
            libObjc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", LIBRARY_ARENA);
            libCf = SymbolLookup.libraryLookup(
                    "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", LIBRARY_ARENA);
            SymbolLookup.libraryLookup("/System/Library/Frameworks/Foundation.framework/Foundation", LIBRARY_ARENA);
            SymbolLookup.libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit", LIBRARY_ARENA);
            SymbolLookup.libraryLookup("/System/Library/Frameworks/WebKit.framework/WebKit", LIBRARY_ARENA);
            if (libSystem == null) {
                loadMainThreadCheck();
            }
            msgSend = libObjc.find("objc_msgSend").orElseThrow(() -> new LinkageError("objc_msgSend not found"));
            poolPush = libObjc.find("objc_autoreleasePoolPush")
                    .orElseThrow(() -> new LinkageError("objc_autoreleasePoolPush not found"));
            poolPop = libObjc.find("objc_autoreleasePoolPop")
                    .orElseThrow(() -> new LinkageError("objc_autoreleasePoolPop not found"));
        }
    }

    public static SymbolLookup libObjc() {
        return require(libObjc, "libobjc");
    }

    public static SymbolLookup libCf() {
        return require(libCf, "CoreFoundation");
    }

    private static SymbolLookup require(SymbolLookup lookup, String what) {
        if (lookup == null) {
            throw new IllegalStateException(what + " is not loaded; call loadLibraries first");
        }
        return lookup;
    }

    public static MemorySegment symbol(SymbolLookup library, String name) {
        return library.find(name).orElseThrow(() -> new LinkageError("symbol not found: " + name));
    }

    public static MethodHandle downcall(SymbolLookup library, String name, FunctionDescriptor descriptor) {
        return DOWNCALLS.computeIfAbsent(new SymbolKey(symbol(library, name), descriptor),
                key -> LINKER.downcallHandle(key.address(), key.descriptor()));
    }

    public static MethodHandle msgSend(FunctionDescriptor descriptor) {
        return DOWNCALLS.computeIfAbsent(new SymbolKey(msgSend, descriptor),
                key -> LINKER.downcallHandle(key.address(), key.descriptor()));
    }

    public static Object invoke(MethodHandle handle, Object... args) {
        try {
            return handle.invokeWithArguments(args);
        } catch (Throwable t) {
            throw new IllegalStateException("native call failed", t);
        }
    }

    // ---- objc_msgSend helpers (integer/pointer, boolean, long returns) ----

    public static MemorySegment sendObj(MemorySegment self, String selector, Object... args) {
        return (MemorySegment) send(MemorySegment.class, self, selector, args);
    }

    public static long sendLong(MemorySegment self, String selector, Object... args) {
        return (long) send(long.class, self, selector, args);
    }

    public static void sendVoid(MemorySegment self, String selector, Object... args) {
        send(void.class, self, selector, args);
    }

    public static boolean sendBool(MemorySegment self, String selector, Object... args) {
        return (boolean) send(boolean.class, self, selector, args);
    }

    private static Object send(Class<?> returnType, MemorySegment self, String selector, Object... args) {
        Class<?>[] params = new Class<?>[args.length + 2];
        params[0] = MemorySegment.class;
        params[1] = MemorySegment.class;
        for (int i = 0; i < args.length; i++) {
            params[i + 2] = layoutClass(args[i]);
        }
        MethodHandle handle = msgSend(descriptor(returnType, params));
        Object[] full = new Object[args.length + 2];
        full[0] = self;
        full[1] = sel(selector);
        System.arraycopy(args, 0, full, 2, args.length);
        return invoke(handle, full);
    }

    private static Class<?> layoutClass(Object arg) {
        if (arg == null || arg instanceof MemorySegment) {
            return MemorySegment.class;
        }
        if (arg instanceof Boolean) {
            return boolean.class;
        }
        if (arg instanceof Integer) {
            return int.class;
        }
        if (arg instanceof Double) {
            return double.class;
        }
        return long.class;
    }

    public static FunctionDescriptor descriptor(Class<?> returnType, Class<?>... paramTypes) {
        MemoryLayout[] layouts = new MemoryLayout[paramTypes.length];
        for (int i = 0; i < paramTypes.length; i++) {
            layouts[i] = layout(paramTypes[i]);
        }
        if (returnType == void.class) {
            return FunctionDescriptor.ofVoid(layouts);
        }
        return FunctionDescriptor.of(layout(returnType), layouts);
    }

    public static FunctionDescriptor descriptorOf(MethodType type) {
        return descriptor(type.returnType(), type.parameterList().toArray(Class<?>[]::new));
    }

    public static MemoryLayout layout(Class<?> type) {
        if (type == MemorySegment.class) {
            return ADDRESS;
        }
        if (type == boolean.class) {
            return ValueLayout.JAVA_BOOLEAN;
        }
        if (type == long.class) {
            return ValueLayout.JAVA_LONG;
        }
        if (type == int.class) {
            return ValueLayout.JAVA_INT;
        }
        if (type == double.class) {
            return ValueLayout.JAVA_DOUBLE;
        }
        throw new IllegalArgumentException("unsupported native type: " + type);
    }

    // ---- selectors, classes, allocations ----

    public static MemorySegment sel(String name) {
        return SELECTORS.computeIfAbsent(name,
                n -> (MemorySegment) invoke(downcall(libObjc, "sel_registerName",
                        descriptor(MemorySegment.class, MemorySegment.class)), allocUtf8(n)));
    }

    public static MemorySegment cls(String name) {
        return CLASSES.computeIfAbsent(name, n -> {
            MemorySegment klass = (MemorySegment) invoke(downcall(libObjc, "objc_getClass",
                    descriptor(MemorySegment.class, MemorySegment.class)), allocUtf8(n));
            if (klass.address() == 0) {
                throw new LinkageError("Objective-C class not found: " + n);
            }
            return klass;
        });
    }

    public static MemorySegment allocUtf8(String s) {
        byte[] bytes = (s + "\0").getBytes(StandardCharsets.UTF_8);
        MemorySegment segment = LIBRARY_ARENA.allocate(bytes.length, 1);
        MemorySegment.copy(bytes, 0, segment, ValueLayout.JAVA_BYTE, 0, bytes.length);
        return segment;
    }

    public static MemorySegment utf8(Arena arena, String s) {
        byte[] bytes = (s + "\0").getBytes(StandardCharsets.UTF_8);
        MemorySegment segment = arena.allocate(bytes.length, 1);
        MemorySegment.copy(bytes, 0, segment, ValueLayout.JAVA_BYTE, 0, bytes.length);
        return segment;
    }

    public static MemorySegment allocRect(Arena arena, double width, double height) {
        MemorySegment rect = arena.allocate(NSRECT);
        rect.set(ValueLayout.JAVA_DOUBLE, 0, 0);
        rect.set(ValueLayout.JAVA_DOUBLE, 8, 0);
        rect.set(ValueLayout.JAVA_DOUBLE, 16, width);
        rect.set(ValueLayout.JAVA_DOUBLE, 24, height);
        return rect;
    }

    public static MemorySegment alloc(MemorySegment klass) {
        MemorySegment instance = sendObj(sendObj(klass, "alloc"), "init");
        if (instance.address() == 0) {
            throw new IllegalStateException("alloc/init returned nil for " + klass);
        }
        return instance;
    }

    /** Creates an autoreleased NSString; the byte buffer lives in the given arena. */
    public static MemorySegment nsString(Arena arena, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        MemorySegment buffer = arena.allocate(Math.max(bytes.length, 1), 1);
        MemorySegment.copy(bytes, 0, buffer, ValueLayout.JAVA_BYTE, 0, bytes.length);
        MemorySegment str = sendObj(sendObj(cls("NSString"), "alloc"), "initWithBytes:length:encoding:",
                buffer, (long) bytes.length, (long) NS_UTF8StringEncoding);
        return sendObj(str, "autorelease");
    }

    /** Reads an NSString as a Java string. */
    public static String javaString(MemorySegment nsString) {
        if (nsString == null || nsString.address() == 0) {
            return "";
        }
        MemorySegment utf8 = sendObj(nsString, "UTF8String");
        if (utf8.address() == 0) {
            return "";
        }
        long length = sendLong(nsString, "lengthOfBytesUsingEncoding:", (long) NS_UTF8StringEncoding);
        byte[] bytes = new byte[(int) length];
        MemorySegment.copy(utf8.reinterpret(length), ValueLayout.JAVA_BYTE, 0, bytes, 0, (int) length);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static void retain(MemorySegment obj) {
        if (obj != null && obj.address() != 0) {
            sendObj(obj, "retain");
        }
    }

    public static void release(MemorySegment obj) {
        if (obj != null && obj.address() != 0) {
            sendObj(obj, "release");
        }
    }

    // ---- autorelease pool ----

    public static long poolPush() {
        return (long) invoke(LINKER.downcallHandle(poolPush, FunctionDescriptor.of(ValueLayout.JAVA_LONG)));
    }

    public static void poolPop(long pool) {
        invoke(LINKER.downcallHandle(poolPop, FunctionDescriptor.ofVoid(ValueLayout.JAVA_LONG)), pool);
    }

    public static void withPool(Runnable body) {
        long pool = poolPush();
        try {
            body.run();
        } finally {
            poolPop(pool);
        }
    }

    // ---- class registration with upcall-stub method implementations ----

    public record ObjcMethod(String selector, String encoding, MethodHandle imp) {}

    public static MemorySegment registerClass(Arena stubArena, String name, String superName,
                                              List<String> protocols, ObjcMethod... methods) {
        MemorySegment klass = (MemorySegment) invoke(downcall(libObjc, "objc_allocateClassPair",
                descriptor(MemorySegment.class, MemorySegment.class, MemorySegment.class, long.class)),
                cls(superName), utf8(stubArena, name), 0L);
        if (klass.address() == 0) {
            throw new IllegalStateException("objc_allocateClassPair failed for " + name);
        }
        MethodHandle addMethod = downcall(libObjc, "class_addMethod",
                descriptor(boolean.class, MemorySegment.class, MemorySegment.class, MemorySegment.class, MemorySegment.class));
        for (ObjcMethod method : methods) {
            MemorySegment stub = LINKER.upcallStub(method.imp(), descriptorOf(method.imp().type()), stubArena);
            boolean added = (boolean) invoke(addMethod, klass, sel(method.selector()), stub,
                    utf8(stubArena, method.encoding()));
            if (!added) {
                throw new IllegalStateException("class_addMethod failed: " + name + " " + method.selector());
            }
        }
        MethodHandle getProtocol = downcall(libObjc, "objc_getProtocol",
                descriptor(MemorySegment.class, MemorySegment.class));
        MethodHandle addProtocol = downcall(libObjc, "class_addProtocol",
                descriptor(boolean.class, MemorySegment.class, MemorySegment.class));
        for (String protocol : protocols) {
            MemorySegment proto = (MemorySegment) invoke(getProtocol, utf8(stubArena, protocol));
            if (proto.address() != 0) {
                invoke(addProtocol, klass, proto);
            }
        }
        invoke(downcall(libObjc, "objc_registerClassPair", descriptor(void.class, MemorySegment.class)), klass);
        return klass;
    }

    /** Invokes a block handed over by the system: the function pointer sits at offset 16
     * of the block literal. */
    public static void callBlock(MemorySegment block, Object... args) {
        if (block == null || block.address() == 0) {
            throw new IllegalStateException("cannot call a nil block");
        }
        MemorySegment fn = block.reinterpret(32).get(ADDRESS, 16);
        Class<?>[] params = new Class<?>[args.length + 1];
        Object[] full = new Object[args.length + 1];
        params[0] = MemorySegment.class;
        full[0] = block;
        for (int i = 0; i < args.length; i++) {
            params[i + 1] = layoutClass(args[i]);
            full[i + 1] = args[i];
        }
        invoke(LINKER.downcallHandle(fn, descriptor(void.class, params)), full);
    }
}
