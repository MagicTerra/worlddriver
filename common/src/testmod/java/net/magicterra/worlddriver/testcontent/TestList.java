package net.magicterra.worlddriver.testcontent;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * A vanilla list far taller than the window, each row holding one button, as the key-binds and options lists do. A row
 * lays its button out only as it draws, so the button of a row never drawn sits at the corner it was made at. A click
 * renames its button, which screen.tree reads back.
 *
 * <p>Opened on the client by a system message starting {@link #OPEN}, so a test on the server can open it.
 */
public final class TestList {

    /** The system message that opens the list's screen on the client. */
    public static final String OPEN = "wd.listTest:open";

    /** How many rows the list holds: at 24 a row, several windows' worth. */
    public static final int ROWS = 60;

    /**
     * Row {@code i}'s button reads {@code ROW + i}, and {@link #CLICKED} after that once clicked. Constants, like the
     * others here, so a test on the server reads them without loading this class, whose screen exists only on a client.
     */
    public static final String ROW = "Row ";

    /** What a clicked button's label ends with. */
    public static final String CLICKED = " clicked";

    private TestList() {}

    /** Opens the list's screen when {@code message} asks to. Client thread. */
    static void received(String message) {
        if (message.startsWith(OPEN)) {
            Minecraft.getInstance().setScreen(new ListScreen());
        }
    }

    /** The screen the list fills. */
    static final class ListScreen extends Screen {
        ListScreen() {
            super(Component.literal("List test"));
        }

        @Override
        protected void init() {
            Rows rows = new Rows(Minecraft.getInstance(), width, height - 64, 32);
            for (int i = 0; i < ROWS; i++) {
                rows.addRow(i);
            }
            addRenderableWidget(rows);
        }
    }

    private static final class Rows extends ContainerObjectSelectionList<Row> {
        Rows(Minecraft mc, int width, int height, int top) {
            super(mc, width, height, top, 24);
        }

        void addRow(int i) {
            addEntry(new Row(i));
        }
    }

    private static final class Row extends ContainerObjectSelectionList.Entry<Row> {
        private final Button button;

        Row(int i) {
            button = Button.builder(Component.literal(ROW + i), b -> b.setMessage(Component.literal(ROW + i + CLICKED)))
                    .size(120, 20)
                    .build();
        }

        @Override
        public void render(
                GuiGraphics g,
                int index,
                int top,
                int left,
                int width,
                int height,
                int mouseX,
                int mouseY,
                boolean hovering,
                float partialTick) {
            button.setPosition(left, top);
            button.render(g, mouseX, mouseY, partialTick);
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return List.of(button);
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return List.of(button);
        }
    }
}
