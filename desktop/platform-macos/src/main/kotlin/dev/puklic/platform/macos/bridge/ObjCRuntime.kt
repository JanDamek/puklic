package dev.puklic.platform.macos.bridge

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure

/**
 * Minimal JNA binding of the Objective-C runtime (`libobjc`) and Grand Central Dispatch: just enough to build an
 * `NSStatusItem` with a menu from the JVM. `objc_msgSend` is declared once per argument shape because Apple's arm64
 * ABI passes variadic arguments differently from fixed ones, so a varargs declaration would be wrong there.
 */
internal interface ObjCRuntime : Library {
    fun objc_getClass(name: String): Pointer
    fun sel_registerName(name: String): Pointer
    fun objc_allocateClassPair(superclass: Pointer, name: String, extraBytes: Long): Pointer
    fun objc_registerClassPair(cls: Pointer)
    fun class_addMethod(cls: Pointer, selector: Pointer, imp: Callback, types: String): Boolean

    fun objc_msgSend(receiver: Pointer, selector: Pointer): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, arg: Pointer?): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, arg: Long): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, arg: Double): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, arg: String): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, arg: NSSize): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, first: Pointer?, second: Long): Pointer?
    fun objc_msgSend(receiver: Pointer, selector: Pointer, first: Pointer?, second: Pointer?, third: Pointer?): Pointer?

    companion object {
        val instance: ObjCRuntime by lazy { Native.load("objc", ObjCRuntime::class.java) }
    }
}

/** `NSSize` passed by value. */
@Structure.FieldOrder("width", "height")
internal open class NSSize(@JvmField var width: Double = 0.0, @JvmField var height: Double = 0.0) :
    Structure(), Structure.ByValue

/** Target/action IMP signature `void (id self, SEL _cmd, id sender)`. */
internal fun interface ActionImp : Callback {
    fun invoke(self: Pointer, command: Pointer, sender: Pointer?)
}

/** `dispatch_function_t`: `void (void *context)`. */
internal fun interface DispatchWork : Callback {
    fun invoke(context: Pointer?)
}

internal interface LibDispatch : Library {
    fun dispatch_async_f(queue: Pointer, context: Pointer?, work: DispatchWork)

    companion object {
        val instance: LibDispatch by lazy { Native.load("System", LibDispatch::class.java) }
        val mainQueue: Pointer by lazy { NativeLibrary.getInstance("System").getGlobalVariableAddress("_dispatch_main_q") }
    }
}

internal fun ObjCRuntime.sel(name: String): Pointer = sel_registerName(name)

/** Sends a message whose receiver and result are never `nil`. */
internal fun ObjCRuntime.send(receiver: Pointer, selector: String): Pointer =
    checkNotNull(objc_msgSend(receiver, sel(selector))) { "$selector returned nil" }

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, arg: Pointer?): Pointer =
    objc_msgSend(receiver, sel(selector), arg) ?: receiver

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, arg: Long): Pointer =
    objc_msgSend(receiver, sel(selector), arg) ?: receiver

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, arg: Double): Pointer =
    checkNotNull(objc_msgSend(receiver, sel(selector), arg)) { "$selector returned nil" }

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, arg: String): Pointer =
    checkNotNull(objc_msgSend(receiver, sel(selector), arg)) { "$selector returned nil" }

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, arg: NSSize): Pointer =
    objc_msgSend(receiver, sel(selector), arg) ?: receiver

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, first: Pointer?, second: Long): Pointer =
    checkNotNull(objc_msgSend(receiver, sel(selector), first, second)) { "$selector returned nil" }

internal fun ObjCRuntime.send(receiver: Pointer, selector: String, first: Pointer?, second: Pointer?, third: Pointer?): Pointer =
    checkNotNull(objc_msgSend(receiver, sel(selector), first, second, third)) { "$selector returned nil" }

/** Sends a message whose result may legitimately be `nil`. */
internal fun ObjCRuntime.sendOrNull(receiver: Pointer, selector: String): Pointer? = objc_msgSend(receiver, sel(selector))

/** Sends a message returning an integer (`NSUInteger`, `NSInteger`, `BOOL`) in the result register. */
internal fun ObjCRuntime.sendInt(receiver: Pointer, selector: String): Long =
    Pointer.nativeValue(objc_msgSend(receiver, sel(selector)))
