/*
 * *****************************************************************************
 * Copyright (C) 2014-2026 Dennis Sheirer
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 * ****************************************************************************
 */

package io.github.dsheirer.gui.playlist.channel;

import java.util.HashMap;
import java.util.Map;
import javafx.scene.control.TextField;

/**
 * AP-fork (1.1.0-ap-4): tells whether the user changed the text of a number box beside a slider.
 *
 * The NBFM editor's number boxes used to apply their text to the slider whenever the cursor left them, changed or
 * not.  That marked the channel as modified - so the editor asked to save a channel nobody had changed - and moved
 * the slider to the rounded number that the box displays.  A box is now applied only when its text differs from the
 * text it had when the cursor entered it, or since it was last applied or loaded.
 */
class NumberBoxEdits
{
    private final Map<TextField,String> mText = new HashMap<>();

    /**
     * The cursor entered the box: remember what it shows.
     */
    void entered(TextField field)
    {
        mText.put(field, field.getText());
    }

    /**
     * The box's text was applied to its slider, or put back: what it shows now is no longer an edit.
     */
    void applied(TextField field)
    {
        mText.put(field, field.getText());
    }

    /**
     * Another channel was loaded into the boxes: what each shows now is no longer an edit.
     */
    void loaded()
    {
        mText.replaceAll((field, text) -> field.getText());
    }

    /**
     * Indicates if the user changed the box's text.  A box that the cursor never entered counts as changed, so its
     * text is applied as before.
     */
    boolean isEdited(TextField field)
    {
        String text = mText.get(field);
        return text == null || !text.equals(field.getText());
    }
}
