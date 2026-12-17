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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AP-fork (1.1.0-ap-4): the NBFM editor's number boxes are applied only when their text was changed, so leaving a box
 * no longer marks the channel as modified.
 */
public class NumberBoxEditsTest
{
    @BeforeAll
    static void startToolkit() throws Exception
    {
        System.setProperty("glass.platform", "Headless");
        CompletableFuture<Void> started = new CompletableFuture<>();

        try
        {
            Platform.startup(() -> started.complete(null));
        }
        catch(IllegalStateException alreadyStarted)
        {
            started.complete(null);
        }

        started.get(10, TimeUnit.SECONDS);
    }

    @Test
    void leavingABoxWithoutChangingItIsNotAnEdit()
    {
        NumberBoxEdits edits = new NumberBoxEdits();
        TextField cutoff = new TextField("2800 Hz");
        edits.entered(cutoff);
        assertFalse(edits.isEdited(cutoff), "The cursor entered the box and left it");
    }

    @Test
    void typingADifferentNumberIsAnEdit()
    {
        NumberBoxEdits edits = new NumberBoxEdits();
        TextField cutoff = new TextField("2800 Hz");
        edits.entered(cutoff);
        cutoff.setText("3000");
        assertTrue(edits.isEdited(cutoff));

        //Applied and shown as "3000 Hz": leaving the box after Enter is not a second edit
        cutoff.setText("3000 Hz");
        edits.applied(cutoff);
        assertFalse(edits.isEdited(cutoff));
    }

    @Test
    void retypingTheSameTextIsNotAnEdit()
    {
        NumberBoxEdits edits = new NumberBoxEdits();
        TextField gain = new TextField("2.0x (6.0 dB)");
        edits.entered(gain);
        gain.setText("");
        gain.setText("2.0x (6.0 dB)");
        assertFalse(edits.isEdited(gain));
    }

    @Test
    void loadingAnotherChannelIntoABoxThatHasTheCursorIsNotAnEdit()
    {
        NumberBoxEdits edits = new NumberBoxEdits();
        TextField hold = new TextField("500 ms");
        TextField cutoff = new TextField("2800 Hz");
        edits.entered(hold);
        edits.entered(cutoff);

        //Another channel is selected: the editor writes its numbers into the boxes
        hold.setText("300 ms");
        cutoff.setText("3200 Hz");
        edits.loaded();

        assertFalse(edits.isEdited(hold));
        assertFalse(edits.isEdited(cutoff));

        hold.setText("350");
        assertTrue(edits.isEdited(hold), "A change after the load is an edit");
    }

    @Test
    void aBoxTheCursorNeverEnteredIsAppliedAsBefore()
    {
        NumberBoxEdits edits = new NumberBoxEdits();
        assertTrue(edits.isEdited(new TextField("80%")));
    }
}
