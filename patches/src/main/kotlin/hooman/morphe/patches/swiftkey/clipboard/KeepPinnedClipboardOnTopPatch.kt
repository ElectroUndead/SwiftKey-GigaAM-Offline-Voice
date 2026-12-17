package hooman.morphe.patches.swiftkey.clipboard

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.removeInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.addFreeRegisters
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import hooman.morphe.patches.swiftkey.swiftKeyCompatibility

private const val ORDER = "Lapp/morphe/extension/swiftkey/PinnedClipboardOrder;"
private const val CLIP = "Lx90/v;"
private const val MODEL = "Lx90/o;"
private const val LOADER = "Ljp/u;"
private const val STORE = "Lx90/y;"
private const val ITEMS = "$STORE->a:Ljava/util/ArrayList;"
private const val ADD = "$STORE->a(I${CLIP})Z"
private const val LISTENER = "Lx90/l;"
private const val ADAPTER = "Ly90/e;"
private const val CHANGE = "$LISTENER->a(I)V"
private const val INSERT = "$LISTENER->h(I)V"
private const val MOVE = "$MODEL->e(IIZLsz/p0;)V"

private fun method(owner: String, name: String, type: String, vararg params: String) =
    Fingerprint(definingClass = owner, name = name, returnType = type, parameters = params.toList())

private fun MutableMethod.verifySize(registers: Int, size: Int) {
    if (implementation?.registerCount != registers || instructions.size != size)
        throw PatchException("SwiftKey clipboard instructions changed in $this")
}

private fun MutableMethod.verifyCall(index: Int, reference: String, vararg registers: Int) {
    val instruction = instructions[index]
    val call = instruction as? FiveRegisterInstruction
    if (call == null || (instruction as? ReferenceInstruction)?.reference?.toString() != reference ||
        call.registerCount != registers.size ||
        listOf(call.registerC, call.registerD, call.registerE, call.registerF, call.registerG)
            .take(registers.size) != registers.toList()
    ) throw PatchException("Unexpected clipboard call at $this#$index")
}

private fun MutableMethod.verifyInstruction(index: Int, opcode: Opcode, reference: String? = null) {
    val instruction = instructions[index]
    if (instruction.opcode != opcode ||
        (reference != null && (instruction as? ReferenceInstruction)?.reference?.toString() != reference)
    ) throw PatchException("Unexpected clipboard instruction at $this#$index")
}

@Suppress("unused")
val keepPinnedClipboardOnTopPatch = bytecodePatch(
    name = "Закреплённое из буфера — сверху",
    description = "Держит закреплённые элементы буфера выше новых копий в буфере SwiftKey. Порядок внутри каждой группы можно менять. Работает независимо от бесконечной истории.",
    default = false,
) {
    compatibleWith(swiftKeyCompatibility)
    extendWith("extensions/swiftkey.mpe")
    execute {
        val add = method(MODEL, "a", "V", CLIP, "Lsz/p0;").method
        val move = method(MODEL, "e", "V", "I", "I", "Z", "Lsz/p0;").method
        val toggle = method(MODEL, "g", "V", "J").method
        val load = method(LOADER, "b", "V").method
        val cloudInsert = method("Lt90/i;", "h", "V", "I").method
        val cloudMerge = method("Lcj0/y;", "invokeSuspend", "Ljava/lang/Object;", "Ljava/lang/Object;").method
        val adapter = mutableClassDefBy(ADAPTER)
        val tips = adapter.methods.single { it.name == "<init>" }
        val displayMove = method(ADAPTER, "k", "V", "I", "Z", "I").method
        val displayInsert = method(ADAPTER, "h", "V", "I").method
        val drag = method("Ly90/a;", "n", "Z", "Landroidx/recyclerview/widget/RecyclerView;",
            "Lra/m2;", "Lra/m2;").method

        add.verifySize(15, 138)
        add.verifyCall(112, ADD, 5, 6, 13)
        add.verifyCall(123, INSERT, 1, 6)
        move.verifySize(9, 36)
        move.verifyCall(14, "Ljava/util/ArrayList;->get(I)Ljava/lang/Object;", 1, 5)
        move.verifyCall(19, ADD, 0, 6, 1)
        toggle.verifySize(9, 47)
        toggle.verifyInstruction(16, Opcode.IPUT_BOOLEAN, "$CLIP->h:Z")
        toggle.verifyInstruction(25, Opcode.IF_NEZ)
        toggle.verifyCall(27, MOVE, 6, 8, 1, 3, 0)
        toggle.verifyInstruction(37, Opcode.IF_NEZ)
        toggle.verifyInstruction(38, Opcode.MOVE)
        toggle.verifyInstruction(39, Opcode.GOTO)
        toggle.verifyInstruction(40, Opcode.MOVE)
        toggle.verifyCall(41, CHANGE, 4, 5)
        load.verifySize(8, 124)
        load.verifyCall(103, ADD, 0, 4, 5)
        load.verifyInstruction(107, Opcode.IPUT_BOOLEAN, "$LOADER->b:Z")
        cloudInsert.verifySize(13, 40)
        cloudInsert.verifyInstruction(3, Opcode.IF_NEZ)
        cloudInsert.verifyInstruction(4, Opcode.CONST_4)
        cloudInsert.verifyCall(6, "$MODEL->c(I)$CLIP", 9, 12)
        cloudMerge.verifySize(7, 85)
        cloudMerge.verifyCall(21, "$MODEL->f($CLIP)V", 0, 2)
        cloudMerge.verifyInstruction(26, Opcode.INVOKE_INTERFACE, "Ljava/lang/Iterable;->iterator()Ljava/util/Iterator;")
        cloudMerge.verifyCall(59, CHANGE, 4, 2)
        tips.verifySize(39, 128)
        tips.verifyCall(107, ADD, 9, 8, 10)
        tips.verifyCall(117, INSERT, 10, 8)
        drag.verifySize(6, 17)
        drag.verifyInstruction(6, Opcode.IPUT, "Ly90/a;->j:I")
        drag.verifyCall(14, MOVE, 0, 3, 4, 1, 5)

        val pinFlag = mutableClassDefBy(ORDER).methods.single { it.name == "isPinned" }
            .addFreeRegisters(1).first
        pinFlag.removeInstructions(0, pinFlag.instructions.size)
        pinFlag.addInstructions(0, """
            check-cast p0, $CLIP
            iget-boolean v0, p0, $CLIP->h:Z
            return v0
        """.trimIndent())

        // New pins go to zero. New ordinary clips go immediately below the pins.
        // Keep the actual insertion index in the register used by listeners.
        add.addInstructionsWithLabels(112, """
            iget-boolean v0, v13, $CLIP->h:Z
            if-nez v0, :insert
            iget-object v0, v5, $ITEMS
            invoke-static {v0}, $ORDER->firstUnpinned(Ljava/util/List;)I
            move-result v6
        """.trimIndent(), ExternalLabel("insert", add.getInstruction(112)))

        // Load old histories in their stored order, then stably group once before
        // making the populated model available to the views.
        load.addInstructions(107, """
            iget-object v3, v7, $LOADER->c:Ljava/lang/Object;
            check-cast v3, $STORE
            iget-object v3, v3, $ITEMS
            invoke-static {v3}, $ORDER->group(Ljava/util/List;)V
        """.trimIndent())

        // Once the flag is cleared, the number of remaining pins is the
        // destination. The native move reports matching old and new positions.
        toggle.replaceInstruction(40, "move v5, v1")
        toggle.replaceInstruction(39, "nop")
        toggle.replaceInstruction(38, "nop")
        toggle.replaceInstruction(37, "nop")
        toggle.replaceInstruction(25, "nop")
        toggle.addInstructionsWithLabels(25, """
            if-eqz v2, :move_clip
            iget-object v3, v6, $MODEL->e:$LOADER
            iget-object v3, v3, $LOADER->c:Ljava/lang/Object;
            check-cast v3, $STORE
            iget-object v3, v3, $ITEMS
            invoke-static {v3}, $ORDER->pinCount(Ljava/util/List;)I
            move-result v1
        """.trimIndent(), ExternalLabel("move_clip", toggle.getInstruction(26)))

        // Drag and accessibility moves can reorder a group, but only pin/unpin
        // (v7) can cross its boundary. Validate before mutating the list.
        move.addInstructionsWithLabels(14, """
            if-nez v7, :get_clip
            invoke-static {v1, v5, v6}, $ORDER->canMove(Ljava/util/List;II)Z
            move-result v2
            if-eqz v2, :ignore_move
        """.trimIndent(), ExternalLabel("get_clip", move.getInstruction(14)),
            ExternalLabel("ignore_move", move.getInstruction(35)))

        drag.replaceInstruction(6, "nop")
        drag.addInstructions(12, "iput v4, v2, Ly90/a;->j:I")
        drag.addInstructionsWithLabels(12, """
            iget-object v1, v0, $MODEL->e:$LOADER
            iget-object v1, v1, $LOADER->c:Ljava/lang/Object;
            check-cast v1, $STORE
            iget-object v1, v1, $ITEMS
            invoke-static {v1, v3, v4}, $ORDER->canMove(Ljava/util/List;II)Z
            move-result v1
            if-nez v1, :accept
            const/4 v1, 0x0
            return v1
        """.trimIndent(), ExternalLabel("accept", drag.getInstruction(12)))

        // The stock cloud uploader assumes newly copied clips always arrive at
        // index zero. Use the actual insertion index and keep its origin check.
        cloudInsert.replaceInstruction(4, "nop")
        cloudInsert.replaceInstruction(3, "nop")

        // Cloud merges can change pin flags in place. Regroup after their normal
        // insertion notifications, then refresh adapters instead of sending a
        // one-row update for a change that can reorder the whole clipboard.
        cloudMerge.addInstructionsWithLabels(59, """
            instance-of v5, v4, $ADAPTER
            if-eqz v5, :notify_listener
            check-cast v4, $ADAPTER
            iget-object v5, v4, $ADAPTER->t:Ljava/util/ArrayList;
            invoke-static {v5}, $ORDER->group(Ljava/util/List;)V
            invoke-virtual {v4}, $ADAPTER->n()V
            goto :next_listener
        """.trimIndent(), ExternalLabel("notify_listener", cloudMerge.getInstruction(59)),
            ExternalLabel("next_listener", cloudMerge.getInstruction(60)))
        cloudMerge.addInstructions(26, """
            iget-object v5, v0, $MODEL->e:$LOADER
            iget-object v5, v5, $LOADER->c:Ljava/lang/Object;
            check-cast v5, $STORE
            iget-object v5, v5, $ITEMS
            invoke-static {v5}, $ORDER->group(Ljava/util/List;)V
        """.trimIndent())

        // Built-in tips use a separate insertion path. Offset both the insert
        // and the UI notification by the number of pins, leaving their loop
        // counter intact.
        tips.replaceInstruction(117, "invoke-interface {v10, v11}, $INSERT")
        tips.replaceInstruction(107, "invoke-virtual {v9, v11, v10}, $ADD")
        tips.addInstructions(107, """
            iget-object v11, v9, $ITEMS
            invoke-static {v11}, $ORDER->firstUnpinned(Ljava/util/List;)I
            move-result v11
            add-int/2addr v11, v8
        """.trimIndent())

        // Search results are a separate list of the same clip objects. A model
        // index can be outside that list, so refresh its pinned grouping instead.
        fun refreshFiltered(method: MutableMethod) {
            val hook = """
                iget-boolean v0, p0, $ADAPTER->u:Z
                if-eqz v0, :normal
                iget-object v0, p0, $ADAPTER->t:Ljava/util/ArrayList;
                invoke-static {v0}, $ORDER->group(Ljava/util/List;)V
                invoke-virtual {p0}, $ADAPTER->n()V
                return-void
            """.trimIndent()
            method.addInstructionsWithLabels(0, hook, ExternalLabel("normal", method.getInstruction(0)))
        }
        refreshFiltered(displayMove.addFreeRegisters(1).first)
        refreshFiltered(displayInsert.addFreeRegisters(1).first)
        if (adapter.methods.any { it.name == "a" && it.parameterTypes == listOf("I") })
            throw PatchException("SwiftKey already overrides the clipboard row update")
        val displayChange = MutableMethod(ImmutableMethod(
            ADAPTER, "a", listOf(ImmutableMethodParameter("I", emptySet(), null)), "V",
            AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, emptySet(), emptySet(),
            ImmutableMethodImplementation(3, emptyList(), emptyList(), emptyList()),
        ))
        displayChange.addInstructions(0, """
            invoke-super {p0, p1}, Lra/n1;->a(I)V
            return-void
        """.trimIndent())
        refreshFiltered(displayChange)
        adapter.methods.add(displayChange)
    }
}
