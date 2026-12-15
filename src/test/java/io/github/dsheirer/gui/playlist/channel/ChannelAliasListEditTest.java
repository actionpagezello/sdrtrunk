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

import io.github.dsheirer.alias.AliasModel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The channel editor's alias list combo box: an alias list added elsewhere in the playlist (for example by creating a
 * channel from Radio Reference) must not mark the open channel as modified, and choosing another list must.
 */
public class ChannelAliasListEditTest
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
    void onlyADifferentAliasListIsAnEdit()
    {
        assertFalse(ChannelConfigurationEditor.isAliasListEdit("Boston", "Boston"));
        assertFalse(ChannelConfigurationEditor.isAliasListEdit(null, "Boston"), "combo box without a value");
        assertFalse(ChannelConfigurationEditor.isAliasListEdit(null, null));
        assertTrue(ChannelConfigurationEditor.isAliasListEdit("Medford", "Boston"));
        assertTrue(ChannelConfigurationEditor.isAliasListEdit("Boston", null), "channel without an alias list");
    }

    /**
     * Same combo box as the editor, in a scene, with the channel's alias list selected.  Every value the combo box
     * reports while alias lists are added is collected and judged with the editor's rule.
     */
    @Test
    void addingAnAliasListElsewhereIsNotAnEdit() throws Exception
    {
        CompletableFuture<List<String>> result = new CompletableFuture<>();

        Platform.runLater(() -> {
            try
            {
                AliasModel aliasModel = new AliasModel();
                aliasModel.addAliasList("Boston");
                aliasModel.addAliasList("Medford");
                aliasModel.addAliasList(null); //the unassignable 'no alias list' entry
                aliasModel.addAliasList("Zebra");

                FilteredList<String> names = new FilteredList<>(aliasModel.aliasListNames(),
                    s -> !s.contentEquals(AliasModel.NO_ALIAS_LIST));
                ComboBox<String> comboBox = new ComboBox<>(names);
                comboBox.setEditable(false);

                //In a scene with its skin created, as in the editor.  No window: closing the last window would
                //shut the JavaFX toolkit down for the tests that follow.
                VBox root = new VBox(comboBox);
                new Scene(root, 300, 100);
                root.applyCss();
                root.layout();

                String channelAliasList = "Medford";
                comboBox.getSelectionModel().select(channelAliasList);

                List<String> edits = new ArrayList<>();
                comboBox.setOnAction(event -> {
                    String selected = comboBox.getSelectionModel().getSelectedItem();

                    if(ChannelConfigurationEditor.isAliasListEdit(selected, channelAliasList))
                    {
                        edits.add(String.valueOf(selected));
                    }
                });

                //Sorts before, between and after the existing names
                aliasModel.addAliasList("Arlington");
                aliasModel.addAliasList("Cambridge");
                aliasModel.addAliasList("Somerville");
                aliasModel.addAliasList("Zulu");

                assertEquals(channelAliasList, comboBox.getSelectionModel().getSelectedItem());
                List<String> afterAdds = new ArrayList<>(edits);

                //The user chooses another list
                comboBox.getSelectionModel().select("Cambridge");

                if(!afterAdds.isEmpty())
                {
                    result.completeExceptionally(new AssertionError("adding alias lists was taken as an edit: " +
                        afterAdds));
                }
                else
                {
                    result.complete(edits);
                }
            }
            catch(Throwable t)
            {
                result.completeExceptionally(t);
            }
        });

        assertEquals(List.of("Cambridge"), result.get(20, TimeUnit.SECONDS), "choosing another list is an edit");
    }
}
