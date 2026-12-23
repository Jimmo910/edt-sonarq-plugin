/**
 * SonarQ in EDT
 * Copyright (C) 2026 Jimmo910
 * Licensed under EPL-2.0
 */

package ru.jimmo.edt.sonarq.ui.issues.swt;

import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.ACC;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleControlAdapter;
import org.eclipse.swt.accessibility.AccessibleControlEvent;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;

import ru.jimmo.edt.sonarq.ui.issues.TextCut;

/**
 * A button drawn the same way on every system: a push button, a link, a tab, a switch or a selector with a menu.
 * It has a full and a short text; a button without a short text shows only its icon in the short form.
 */
final class FlatButton extends Canvas
{
    /** How the button looks and behaves. */
    enum Kind
    {
        /** A push button. */
        PUSH,
        /** The main push button of a page. */
        PRIMARY,
        /** A link. */
        LINK,
        /** A tab; the owner draws the frame around all tabs. */
        TAB,
        /** A switch that is on or off. */
        SWITCH,
        /** Opens a menu. */
        SELECTOR
    }

    private static final int PADDING = 10;

    private static final int GAP = 5;

    private static final int ICON = 16;

    private static final int ARROW = 7;

    private static final int RADIUS = 8;

    private final Kind kind;

    private final IssueIcons icons;

    private String text = ""; //$NON-NLS-1$

    private String shortText = ""; //$NON-NLS-1$

    private String name = ""; //$NON-NLS-1$

    private String icon;

    private boolean shortForm;

    /** Whether not even the short text is shown. */
    private boolean iconOnly;

    private boolean chosen;

    private boolean passive;

    private boolean hovered;

    private boolean pressed;

    private boolean ring;

    private Runnable action = () ->
    {
    };

    /**
     * @param parent the parent, not {@code null}
     * @param kind the look and behaviour, not {@code null}
     * @param icons the icons, not {@code null}
     */
    FlatButton(Composite parent, Kind kind, IssueIcons icons)
    {
        super(parent, SWT.DOUBLE_BUFFERED);
        this.kind = kind;
        this.icons = icons;
        addListener(SWT.Paint, event -> paint(event.gc));
        addListener(SWT.MouseEnter, _ -> setHovered(true));
        addListener(SWT.MouseExit, _ -> setHovered(false));
        addListener(SWT.MouseDown, this::mouseDown);
        addListener(SWT.MouseUp, this::mouseUp);
        addListener(SWT.KeyDown, this::keyDown);
        addListener(SWT.Traverse, event -> event.doit = event.detail == SWT.TRAVERSE_TAB_NEXT
            || event.detail == SWT.TRAVERSE_TAB_PREVIOUS);
        addListener(SWT.FocusIn, _ -> setRing(!hovered));
        addListener(SWT.FocusOut, _ -> setRing(false));
        describeForAccessibility();
    }

    /**
     * Sets the texts.
     *
     * @param full the full text, not {@code null}
     * @param brief the text of the short form, which a selector
     *     also uses when the full one does not fit; empty to show only the icon, not {@code null}
     */
    void setTexts(String full, String brief)
    {
        if (!full.equals(text) || !brief.equals(shortText))
        {
            text = full;
            shortText = brief;
            redraw();
        }
    }

    /**
     * @param newName the name for screen readers when the text alone does not say what the button does
     */
    void setAccessibleName(String newName)
    {
        name = newName;
    }

    /**
     * @param newIcon the name of the icon; a switch always shows it, the others only in the short form
     */
    void setIcon(String newIcon)
    {
        if (!newIcon.equals(icon))
        {
            icon = newIcon;
            redraw();
        }
    }

    void setShortForm(boolean value)
    {
        shortForm = value;
        redraw();
    }

    /**
     * @param value whether only the icon is shown, whatever the form is
     */
    void setIconOnly(boolean value)
    {
        if (iconOnly != value)
        {
            iconOnly = value;
            redraw();
        }
    }

    void setChosen(boolean value)
    {
        if (chosen != value)
        {
            chosen = value;
            redraw();
        }
    }

    /**
     * @param value whether the button is only a label, because there is nothing to choose from
     */
    void setPassive(boolean value)
    {
        passive = value;
        redraw();
    }

    void onPress(Runnable newAction)
    {
        action = newAction;
    }

    /** Does what a click does. */
    void press()
    {
        if (isEnabled() && !passive)
        {
            action.run();
        }
    }

    /** The full text, for tests. */
    String text()
    {
        return text;
    }

    @Override
    public void setEnabled(boolean enabled)
    {
        super.setEnabled(enabled);
        redraw();
    }

    @Override
    public boolean setFocus()
    {
        return !passive && super.setFocus();
    }

    @Override
    public Point computeSize(int widthHint, int heightHint, boolean changed)
    {
        return new Point(widthHint != SWT.DEFAULT ? widthHint : widthOf(shortForm),
            heightHint != SWT.DEFAULT ? heightHint : height());
    }

    /**
     * @param brief whether the short form is asked for
     * @return the width the button needs in that form
     */
    int widthOf(boolean brief)
    {
        return widthOf(brief ? shortText : text, showsIcon(brief));
    }

    /**
     * @return the width the button needs without any text
     */
    int iconWidth()
    {
        return widthOf("", true); //$NON-NLS-1$
    }

    private int widthOf(String shown, boolean withIcon)
    {
        GC gc = new GC(this);
        try
        {
            // Smooth drawing makes a text wider on Windows, so it is measured the way it is painted.
            gc.setAntialias(SWT.ON);
            gc.setFont(kind == Kind.TAB ? Fonts.bold(this) : getFont());
            int width = shown.isEmpty() ? 0 : gc.textExtent(shown).x + 1;
            width += withIcon ? ICON + (shown.isEmpty() ? 0 : GAP) : 0;
            width += kind == Kind.SELECTOR && !passive ? ARROW + GAP : 0;
            return width + 2 * padding(shown);
        }
        finally
        {
            gc.dispose();
        }
    }

    int height()
    {
        GC gc = new GC(this);
        try
        {
            return Math.max(ICON, gc.getFontMetrics().getHeight()) + (kind == Kind.LINK ? 6 : 10);
        }
        finally
        {
            gc.dispose();
        }
    }

    private int padding(String shown)
    {
        if (kind == Kind.LINK || passive)
        {
            return 3;
        }
        return shown.isEmpty() || kind == Kind.SWITCH ? 7 : PADDING;
    }

    private boolean showsIcon(boolean brief)
    {
        return icon != null && (kind == Kind.SWITCH || brief && shortText.isEmpty());
    }

    private void paint(GC gc)
    {
        Rectangle area = getClientArea();
        gc.setBackground(getParent().getBackground());
        gc.fillRectangle(area);
        gc.setAntialias(SWT.ON);
        // The strip behind the tabs is only their frame.
        Palette palette = Palette.of(kind == Kind.TAB ? getParent().getParent() : getParent());
        paintSurface(gc, area, palette);
        String shown = shortForm || kind == Kind.SELECTOR && !shortText.isEmpty() && area.width < widthOf(false)
            ? shortText : text;
        if (iconOnly)
        {
            shown = ""; //$NON-NLS-1$
        }
        int padding = padding(shown);
        int left = padding;
        int right = area.width - padding;
        gc.setForeground(textColor(palette));
        if (kind == Kind.SELECTOR && !passive)
        {
            right -= ARROW;
            paintArrow(gc, right, area.height / 2);
            right -= GAP;
        }
        if (iconOnly || showsIcon(shortForm))
        {
            paintIcon(gc, left, (area.height - ICON) / 2, palette);
            left += ICON + GAP;
        }
        if (!shown.isEmpty())
        {
            gc.setFont(kind == Kind.TAB && chosen ? Fonts.bold(this) : getFont());
            String cut = TextCut.cut(shown, right - left, part -> gc.textExtent(part).x);
            Point size = gc.textExtent(cut);
            int x = kind == Kind.SWITCH || kind == Kind.SELECTOR || passive ? left
                : left + Math.max(0, (right - left - size.x) / 2);
            gc.drawText(cut, x, (area.height - size.y) / 2, true);
            if (kind == Kind.LINK && hovered)
            {
                int y = (area.height + size.y) / 2 - 1;
                gc.drawLine(x, y, x + size.x, y);
            }
        }
        if (ring)
        {
            int inset = kind == Kind.PRIMARY ? 3 : 1;
            gc.setForeground(kind == Kind.PRIMARY ? palette.accentText() : palette.signal());
            gc.setLineWidth(kind == Kind.PRIMARY ? 1 : 2);
            gc.drawRoundRectangle(inset, inset, area.width - 2 * inset, area.height - 2 * inset, RADIUS, RADIUS);
        }
    }

    private void paintSurface(GC gc, Rectangle area, Palette palette)
    {
        if (kind == Kind.LINK || passive)
        {
            return;
        }
        Color surface = surface(palette);
        gc.setBackground(surface);
        if (kind == Kind.TAB)
        {
            paintTab(gc, area, palette);
            return;
        }
        gc.fillRoundRectangle(0, 0, area.width, area.height, RADIUS, RADIUS);
        if (kind != Kind.PRIMARY)
        {
            gc.setForeground(kind == Kind.SWITCH && !chosen ? palette.line() : palette.frame());
            gc.setLineWidth(1);
            gc.drawRoundRectangle(0, 0, area.width - 1, area.height - 1, RADIUS, RADIUS);
        }
    }

    /** Only the outer corners of the strip are round. */
    private void paintTab(GC gc, Rectangle area, Palette palette)
    {
        Color surface = gc.getBackground();
        gc.setBackground(palette.frame());
        gc.fillRectangle(area);
        gc.setBackground(surface);
        Control[] tabs = getParent().getChildren();
        int left = this == tabs[0] ? 0 : RADIUS;
        int right = this == tabs[tabs.length - 1] ? 0 : RADIUS;
        gc.fillRoundRectangle(-left, 0, area.width + left + right, area.height, RADIUS, RADIUS);
    }

    private Color surface(Palette palette)
    {
        if (kind == Kind.PRIMARY)
        {
            return palette.accent();
        }
        if (pressed)
        {
            return palette.pressed();
        }
        if (kind == Kind.TAB && chosen)
        {
            return palette.chosen();
        }
        if (hovered && isEnabled())
        {
            return palette.hover();
        }
        return kind == Kind.SWITCH && !chosen ? getParent().getBackground() : palette.raised();
    }

    private Color textColor(Palette palette)
    {
        if (!isEnabled())
        {
            return palette.frame();
        }
        return switch (kind)
        {
            case PRIMARY -> palette.accentText();
            case LINK -> palette.link();
            case SWITCH -> chosen ? palette.text() : palette.dim();
            case PUSH, TAB, SELECTOR -> palette.text();
        };
    }

    private void paintIcon(GC gc, int x, int y, Palette palette)
    {
        boolean faded = !isEnabled() || kind == Kind.SWITCH && !chosen;
        gc.setAlpha(faded ? 110 : 255);
        gc.drawImage(icons.get(icon, palette.dark()), x, y);
        gc.setAlpha(255);
    }

    private static void paintArrow(GC gc, int x, int middle)
    {
        Color background = gc.getBackground();
        gc.setBackground(gc.getForeground());
        gc.fillPolygon(new int[] { x, middle - 1, x + ARROW, middle - 1, x + ARROW / 2, middle + 3 });
        gc.setBackground(background);
    }

    private void setHovered(boolean value)
    {
        hovered = value;
        pressed &= value;
        setCursor(value && kind == Kind.LINK ? getDisplay().getSystemCursor(SWT.CURSOR_HAND) : null);
        redraw();
    }

    private void setRing(boolean value)
    {
        ring = value;
        redraw();
    }

    private void mouseDown(Event event)
    {
        if (event.button == 1)
        {
            pressed = true;
            redraw();
        }
    }

    private void mouseUp(Event event)
    {
        if (event.button == 1 && pressed)
        {
            pressed = false;
            redraw();
            if (getClientArea().contains(event.x, event.y))
            {
                press();
            }
        }
    }

    private void keyDown(Event event)
    {
        if (event.stateMask == 0 && (event.character == ' ' || event.character == SWT.CR
            || event.keyCode == SWT.KEYPAD_CR))
        {
            press();
        }
    }

    private void describeForAccessibility()
    {
        getAccessible().addAccessibleListener(new AccessibleAdapter()
        {
            @Override
            public void getName(AccessibleEvent event)
            {
                event.result = accessibleName();
            }

            @Override
            public void getHelp(AccessibleEvent event)
            {
                event.result = getToolTipText();
            }
        });
        getAccessible().addAccessibleControlListener(new AccessibleControlAdapter()
        {
            @Override
            public void getRole(AccessibleControlEvent event)
            {
                event.detail = switch (kind)
                {
                    case LINK -> ACC.ROLE_LINK;
                    case TAB -> ACC.ROLE_RADIOBUTTON;
                    case SWITCH -> ACC.ROLE_CHECKBUTTON;
                    case PUSH, PRIMARY, SELECTOR -> ACC.ROLE_PUSHBUTTON;
                };
            }

            @Override
            public void getState(AccessibleControlEvent event)
            {
                event.detail = (passive ? ACC.STATE_NORMAL : ACC.STATE_FOCUSABLE)
                    | (chosen ? ACC.STATE_CHECKED : ACC.STATE_NORMAL)
                    | (isFocusControl() ? ACC.STATE_FOCUSED : ACC.STATE_NORMAL)
                    | (isEnabled() ? ACC.STATE_NORMAL : ACC.STATE_DISABLED);
            }
        });
    }

    /**
     * @return what a screen reader says, never {@code null}
     */
    String accessibleName()
    {
        return name.isEmpty() ? text : name;
    }
}
