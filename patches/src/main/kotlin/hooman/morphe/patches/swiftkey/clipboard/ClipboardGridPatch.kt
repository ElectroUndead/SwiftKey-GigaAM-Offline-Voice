package hooman.morphe.patches.swiftkey.clipboard

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val MOD_SETTINGS = "Lapp/morphe/extension/swiftkey/mods/settings/ModSettings;"
private const val FILTER_BAR = "Lapp/morphe/extension/swiftkey/mods/clipboard/ClipboardFilterBar;"
private const val GRID_RV = "Lcom/touchtype/ui/AutoItemWidthGridRecyclerView;"

private val clipboardSingleColumnPrefFingerprint = Fingerprint(
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("clipboard_single_column_enabled"),
)

private val clipboardGridLayoutSetupFingerprint = Fingerprint(
    returnType = "V",
    parameters = emptyList(),
    custom = { method, _ ->
        val insns = method.implementation?.instructions ?: return@Fingerprint false
        var hasGetDim = false
        var hasFloatPut = false
        var hasIntObjPut = false
        for (insn in insns) {
            when (insn.opcode) {
                Opcode.INVOKE_VIRTUAL -> {
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref?.definingClass == "Landroid/content/res/Resources;" && ref.name == "getDimension") {
                        hasGetDim = true
                    }
                }
                Opcode.IPUT -> {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref?.definingClass == GRID_RV && ref.type == "F") {
                        hasFloatPut = true
                    }
                }
                Opcode.IPUT_OBJECT -> {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref?.definingClass == GRID_RV && ref.type == "Ljava/lang/Integer;") {
                        hasIntObjPut = true
                    }
                }
                else -> Unit
            }
        }
        hasGetDim && hasFloatPut && hasIntObjPut
    },
)

private val clipboardModalBindFingerprint = Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
    custom = { method, _ ->
        val insns = method.implementation?.instructions ?: return@Fingerprint false
        var hasSetIcon = false
        var hasClipItem = false
        for (insn in insns) {
            val ref = (insn as? ReferenceInstruction)?.reference
            if (ref is MethodReference && ref.definingClass == "Lcom/google/android/material/button/MaterialButton;" && ref.name == "setIcon") {
                hasSetIcon = true
            }
            if (ref is FieldReference && ref.definingClass == "Lx90/v;" && ref.name == "c") {
                hasClipItem = true
            }
        }
        hasSetIcon && hasClipItem
    },
)

/**
 * Lets the user override SwiftKey's clipboard panel column layout (Auto / 1 / 2 / 3 columns)
 * using SwiftKey's native StaggeredGridLayoutManager inside AutoItemWidthGridRecyclerView.
 */
@Suppress("unused")
val clipboardGridPatch = bytecodePatch(
    name = "Clipboard grid layout",
    description = "Allows choosing 1, 2, or 3 columns (or Auto) in the SwiftKey clipboard panel using its built-in staggered grid layout.",
) {
    compatibleWith(swiftKeyCompatibility)
    extendWith("extensions/swiftkey.mpe")
    execute {
        val filterClass = mutableClassDefBy(FILTER_BAR)
        val isPatchEnabled = filterClass.methods.singleOrNull { it.name == "isPatchEnabled" }
            ?: throw PatchException("Could not find ClipboardFilterBar.isPatchEnabled()")
        isPatchEnabled.replaceInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )

        // 1. Override clipboard_single_column_enabled getter so both RecyclerView and card ViewHolders stay in sync.
        val singleColMethod = clipboardSingleColumnPrefFingerprint.method
        val singleColInsns = singleColMethod.instructions.toList()
        val returnIdx = singleColInsns.indexOfLast { it.opcode == Opcode.RETURN }
        if (returnIdx < 0) {
            throw PatchException("Clipboard single-column getter has no return instruction.")
        }
        val retReg = (singleColInsns[returnIdx] as OneRegisterInstruction).registerA
        singleColMethod.addInstructions(
            returnIdx,
            """
                invoke-static {v$retReg}, $MOD_SETTINGS->resolveClipboardSingleColumn(Z)Z
                move-result v$retReg
            """.trimIndent(),
        )

        // 2. Override item width & max column count right before StaggeredGridLayoutManager setup.
        val setupMethod = clipboardGridLayoutSetupFingerprint.method
        val setupInsns = setupMethod.instructions.toList()
        val getDimIdx = setupInsns.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_VIRTUAL &&
                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                    it.definingClass == "Landroid/content/res/Resources;" && it.name == "getDimension"
                } == true
        }
        if (getDimIdx < 0 || getDimIdx + 1 >= setupInsns.size || setupInsns[getDimIdx + 1].opcode != Opcode.MOVE_RESULT) {
            throw PatchException("Clipboard grid setup getDimension move-result not found.")
        }
        val widthReg = (setupInsns[getDimIdx + 1] as OneRegisterInstruction).registerA

        val valueOfIdx = setupInsns.withIndex().indexOfFirst { (idx, insn) ->
            idx > getDimIdx && insn.opcode == Opcode.INVOKE_STATIC &&
                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let {
                    it.definingClass == "Ljava/lang/Integer;" && it.name == "valueOf"
                } == true
        }
        if (valueOfIdx < 0) {
            throw PatchException("Clipboard grid setup Integer.valueOf(maxColumns) not found.")
        }
        val maxColReg = (setupInsns[valueOfIdx] as FiveRegisterInstruction).registerC

        // Insert in descending index order so earlier indices remain valid.
        // Attach/refresh ClipboardFilterBar AFTER LayoutManager is installed (at every return-void),
        // so RecyclerView wrapping and filter/notify never collide with StaggeredGridLayoutManager setup
        // or detach active Fresco SwiftKeyDraweeView image loads.
        val returnVoidIndices = setupInsns.indices.filter { setupInsns[it].opcode == Opcode.RETURN_VOID }.reversed()
        for (retIdx in returnVoidIndices) {
            setupMethod.addInstructions(
                retIdx,
                """
                    invoke-static {p0}, $FILTER_BAR->attachToController(Ljava/lang/Object;)V
                """.trimIndent(),
            )
        }
        setupMethod.addInstructions(
            valueOfIdx,
            """
                invoke-static {v$maxColReg}, $MOD_SETTINGS->resolveClipboardMaxColumns(I)I
                move-result v$maxColReg
            """.trimIndent(),
        )
        setupMethod.addInstructions(
            getDimIdx + 2,
            """
                invoke-static {v$widthReg}, $MOD_SETTINGS->resolveClipboardItemWidth(F)F
                move-result v$widthReg
            """.trimIndent(),
        )

        // 3. Replace "Search with Bing" in clipboard item context menu with "Share" (text & images).
        val modalMethod = clipboardModalBindFingerprint.method
        val modalInsns = modalMethod.instructions.toList()
        val unitGetIdx = modalInsns.indexOfLast { insn ->
            insn.opcode == Opcode.SGET_OBJECT &&
                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                    it.type == "Lgm0/g0;" || it.type == "Lkotlin/Unit;"
                } == true
        }
        if (unitGetIdx < 0) {
            throw PatchException("Clipboard modal bind Unit return not found.")
        }
        val controllerReg = modalInsns.firstNotNullOfOrNull { insn ->
            if (insn.opcode == Opcode.CHECK_CAST &&
                ((insn as? ReferenceInstruction)?.reference?.toString() == setupMethod.definingClass)
            ) {
                (insn as OneRegisterInstruction).registerA
            } else {
                null
            }
        } ?: throw PatchException("Clipboard modal bind controller register not found.")
        modalMethod.addInstructions(
            unitGetIdx,
            """
                move-object/from16 v0, p1
                invoke-static {v$controllerReg, v0}, $FILTER_BAR->bindShareAction(Ljava/lang/Object;Ljava/lang/Object;)V
            """.trimIndent(),
        )
    }
}
