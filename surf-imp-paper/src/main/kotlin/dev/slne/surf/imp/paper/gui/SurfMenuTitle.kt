package dev.slne.surf.imp.paper.gui

import dev.slne.surf.api.core.inventory.framework.internal.appendShiftedComponent
import dev.slne.surf.api.core.messages.adventure.buildText
import dev.slne.surf.api.paper.inventory.framework.view.container.component.components.ViewBlockCellComponent
import dev.slne.surf.api.paper.inventory.framework.view.container.component.components.ViewContainerTitleComponent
import dev.slne.surf.api.paper.inventory.framework.view.settings.SurfViewSettingsDefaults
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component

/**
 * Inventory titles in the look of the surf inventory framework, for inventories the framework cannot
 * build (slots the player fills freely). Composed like a framework view's title: the header centred
 * over the slot grid, the whole title in the menu font, which makes the resource pack draw the surf frame.
 */
object SurfMenuTitle {

    @OptIn(InternalSurfApi::class)
    fun of(header: Component, blockedSlots: Collection<Int> = emptyList()): Component {
        // The title only has an estimated width, so it comes after the cells, as in the framework.
        val components = blockedSlots.map { ViewBlockCellComponent.forSlot(it) } + ViewContainerTitleComponent(header)
        return buildText {
            components.forEach { component ->
                append {
                    appendShiftedComponent(component.positionalShift, component.textureWidth) {
                        with(component) { renderComponent() }
                    }
                }
            }
            font(SurfViewSettingsDefaults.DEFAULT_MENU_FONT)
        }
    }
}
