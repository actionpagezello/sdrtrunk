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

import io.github.dsheirer.module.decode.config.DecodeConfiguration;
import io.github.dsheirer.module.decode.config.TrunkedVoiceDecodeConfiguration;
import javafx.geometry.HPos;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.GridPane;
import org.controlsfx.control.ToggleSwitch;

/**
 * AP-fork (ap-38): the controls for the settings that the fork adds to the Motorola Type II and EDACS channel editors:
 * the call limit, ignore unaliased talkgroups and the graphic equalizer.
 */
public class TrunkedVoiceSettingsEditor
{
    private final Spinner<Integer> mCallLimitSpinner = new Spinner<>();
    private final ToggleSwitch mIgnoreUnaliasedSwitch = new ToggleSwitch();
    private final TitledPane mGraphicEQPane = new TitledPane();
    private final GraphicEqualizerEditor mGraphicEqualizerEditor;
    private Runnable mModifiedListener;

    /**
     * Constructs an instance
     * @param modifiedListener to run when the user changes a setting
     */
    public TrunkedVoiceSettingsEditor(Runnable modifiedListener)
    {
        mModifiedListener = modifiedListener;

        mCallLimitSpinner.setDisable(true);
        mCallLimitSpinner.setTooltip(new Tooltip("Longest a followed call may last.  A call normally ends when the " +
            "transmission does.  This limit releases a voice channel that stays open, for example on interference."));
        mCallLimitSpinner.getStyleClass().add(Spinner.STYLE_CLASS_SPLIT_ARROWS_HORIZONTAL);
        mCallLimitSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(
            DecodeConfiguration.CALL_TIMEOUT_MINIMUM, DecodeConfiguration.CALL_TIMEOUT_MAXIMUM,
            TrunkedVoiceDecodeConfiguration.MAXIMUM_CALL_DEFAULT_SECONDS));
        mCallLimitSpinner.getValueFactory().valueProperty().addListener((observable, oldValue, newValue) -> modified());

        mIgnoreUnaliasedSwitch.setDisable(true);
        mIgnoreUnaliasedSwitch.setTooltip(new Tooltip("Calls to a talkgroup with no alias in this channel's alias " +
            "list are listed but not followed - no voice channel, no audio"));
        mIgnoreUnaliasedSwitch.selectedProperty().addListener((observable, oldValue, newValue) -> modified());

        mGraphicEQPane.setText("20-Band Graphic Equalizer (280 Hz - 3 kHz)");
        mGraphicEQPane.setExpanded(false);
        mGraphicEqualizerEditor = new GraphicEqualizerEditor("Apply the 20-band graphic EQ to the voice channel audio");
        mGraphicEqualizerEditor.setOnModified(this::modified);
        mGraphicEQPane.setContent(mGraphicEqualizerEditor);
    }

    private void modified()
    {
        if(mModifiedListener != null)
        {
            mModifiedListener.run();
        }
    }

    /**
     * Adds the ignore unaliased talkgroups and the call limit controls to a grid.
     * @param gridPane to add to
     * @param row first row to use
     * @param sideBySide true to put both in one row of a four column grid, or false to put one below the other in
     * the first two columns
     */
    public void addTo(GridPane gridPane, int row, boolean sideBySide)
    {
        Label ignoreLabel = new Label("Ignore Unaliased Talkgroups");
        GridPane.setHalignment(ignoreLabel, HPos.RIGHT);
        GridPane.setConstraints(ignoreLabel, 0, row);
        gridPane.getChildren().add(ignoreLabel);

        GridPane.setConstraints(mIgnoreUnaliasedSwitch, 1, row);
        gridPane.getChildren().add(mIgnoreUnaliasedSwitch);

        Label callLimitLabel = new Label("Call Limit Seconds");
        GridPane.setHalignment(callLimitLabel, HPos.RIGHT);
        GridPane.setConstraints(callLimitLabel, sideBySide ? 2 : 0, sideBySide ? row : row + 1);
        gridPane.getChildren().add(callLimitLabel);

        GridPane.setConstraints(mCallLimitSpinner, sideBySide ? 3 : 1, sideBySide ? row : row + 1);
        gridPane.getChildren().add(mCallLimitSpinner);
    }

    /**
     * Pane with the graphic equalizer, to add to the editor's panes.
     */
    public TitledPane getGraphicEQPane()
    {
        return mGraphicEQPane;
    }

    /**
     * Shows the settings of a configuration.
     * @param config to show, or null to show the defaults and disable the controls
     */
    public void set(DecodeConfiguration config)
    {
        mCallLimitSpinner.setDisable(config == null);
        mIgnoreUnaliasedSwitch.setDisable(config == null);

        //Showing a configuration is not a change by the user
        Runnable listener = mModifiedListener;
        mModifiedListener = null;

        try
        {
            if(config instanceof TrunkedVoiceDecodeConfiguration trunked)
            {
                mCallLimitSpinner.getValueFactory().setValue(trunked.getMaximumCallSeconds());
                mIgnoreUnaliasedSwitch.setSelected(trunked.getIgnoreUnaliasedTalkgroups());
                mGraphicEqualizerEditor.setSettings(trunked.isGraphicEQEnabled(), trunked.getGraphicEQBandGains());
            }
            else
            {
                mCallLimitSpinner.getValueFactory().setValue(TrunkedVoiceDecodeConfiguration.MAXIMUM_CALL_DEFAULT_SECONDS);
                mIgnoreUnaliasedSwitch.setSelected(false);
                mGraphicEqualizerEditor.setSettings(false, null);
            }
        }
        finally
        {
            mModifiedListener = listener;
        }
    }

    /**
     * Saves the settings to a configuration.
     */
    public void save(TrunkedVoiceDecodeConfiguration config)
    {
        config.setMaximumCallSeconds(mCallLimitSpinner.getValue());
        config.setIgnoreUnaliasedTalkgroups(mIgnoreUnaliasedSwitch.isSelected());
        config.setGraphicEQEnabled(mGraphicEqualizerEditor.isEqualizerEnabled());
        config.setGraphicEQBandGains(mGraphicEqualizerEditor.getGains());
    }
}
