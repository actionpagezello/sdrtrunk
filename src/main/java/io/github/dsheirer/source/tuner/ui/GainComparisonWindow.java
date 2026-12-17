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

package io.github.dsheirer.source.tuner.ui;

import io.github.dsheirer.controller.channel.Channel;
import io.github.dsheirer.controller.channel.ChannelProcessingManager;
import io.github.dsheirer.message.IMessage;
import io.github.dsheirer.module.ProcessingChain;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.tuner.Tuner;
import io.github.dsheirer.source.tuner.TunerController;
import io.github.dsheirer.source.tuner.TunerSignalMonitor;
import io.github.dsheirer.source.tuner.channel.TunerChannelSource;
import io.github.dsheirer.source.tuner.gain.GainLadder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork (gain comparison test, temporary - to be removed once the data is in): runs a GainComparison and shows what
 * the Gain Check, the gain optimizer's rule, decoding and their combination each pick, scored against what the sweep
 * measured.  Everything shown is also written to the application log under "Gain comparison [tuner]".
 */
public class GainComparisonWindow extends Stage
{
    private static final Logger LOG = LoggerFactory.getLogger(GainComparisonWindow.class);

    private final GainSteps mSteps;
    private final Tuner mTuner;
    private final String mTunerName;
    private final Supplier<ChannelProcessingManager> mChannels;
    private final ObservableList<GainComparison.Step> mRows = FXCollections.observableArrayList();
    private final TableView<GainComparison.Step> mTable = new TableView<>(mRows);
    private final Label mProgressLabel = new Label(" ");
    private final TextArea mText = new TextArea();
    private final Button mStartButton = new Button("Start");
    private final Button mStopButton = new Button("Stop");
    private final Button mApplyButton = new Button("Apply Selected Setting");
    private final Button mUndoButton = new Button("Put Back");
    private GainComparison mComparison;
    private GainComparison.Result mResult;
    private List<GainComparison.Step> mMeasured = new ArrayList<>();
    private TunerSignalMonitor.History mHistory;
    private List<String> mControlNames = new ArrayList<>();
    private Map<String,Long> mFrequencies = new java.util.HashMap<>();
    private int mOriginalIndex = -1;
    private int mPreviousIndex = -1;

    public GainComparisonWindow(Window owner, String tunerName, GainSteps steps, Tuner tuner,
                                Supplier<ChannelProcessingManager> channels)
    {
        mSteps = steps;
        mTuner = tuner;
        mTunerName = tunerName;
        mChannels = channels;

        if(owner != null)
        {
            initOwner(owner);
        }

        setTitle("Gain Comparison (test) - " + tunerName);
        long seconds = Math.round(steps.count() * (GainComparison.SETTLE_MS + GainComparison.MEASURE_MS) / 1000.0);
        Label intro = new Label("Test feature.  One sweep through all " + steps.count() + " settings of " +
            steps.getControlName().toLowerCase() + ", about " + (GainComparison.SETTLE_MS +
            GainComparison.MEASURE_MS) / 1000 + " seconds each (about " + (seconds + 59) / 60 + " minutes).  Every " +
            "setting's measurements go to the Gain Check and to the Optimize Gain rule at the same time, and the " +
            "messages each channel on this tuner decodes are counted.  It shows what each would pick, and how each " +
            "pick did for overload and decoding.  The tuner's channels hear the gain changes while it runs.  Nothing " +
            "is changed: your setting (" + steps.label(steps.current()) + ") is put back at the end.  To try a " +
            "setting, select its row and use Apply Selected Setting.");
        intro.setWrapText(true);

        addColumn("Gain", s -> s.label() + (s.index() == mOriginalIndex ? " (yours)" : ""));
        addColumn("Noise Floor", s -> GainSweep.isMeasured(s.ours()) ? format(s.ours().noiseFloorDb(), "%.1f dBFS") :
            "not measured");
        addColumn("Control Ch.", s -> format(s.ours().referenceSnrDb(), "%.1f dB"));
        addColumn("Worst (S+N)/N", s -> worstRatio(s));
        addColumn("Peak", s -> s.window() != null ? format(s.window().peakDbfs(), "%.1f dBFS") : "-");
        addColumn("At Full Scale", s -> s.window() != null ? String.format("%.3f%%", s.window().clippedPercent()) :
            "-");
        addColumn("Messages/s", s -> messageRates(s));
        addColumn("Decoding", s -> decoding(s));
        addColumn("Picked By", s -> pickedBy(s));
        mTable.getColumns().get(mTable.getColumns().size() - 1).setMinWidth(260);
        mTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        mTable.setPrefHeight(360);
        mTable.setRowFactory(table -> new TableRow<>()
        {
            @Override
            protected void updateItem(GainComparison.Step item, boolean empty)
            {
                super.updateItem(item, empty);

                if(empty || item == null)
                {
                    setStyle("");
                }
                else if(mResult != null ? mResult.context().overloaded(item) : item.isOverloaded())
                {
                    setStyle("-fx-background-color: #f5cdcd;");
                }
                else if(!pickedBy(item).isEmpty())
                {
                    setStyle("-fx-background-color: #c8ebc8;");
                }
                else
                {
                    setStyle("");
                }
            }
        });
        VBox.setVgrow(mTable, Priority.ALWAYS);

        mText.setEditable(false);
        mText.setWrapText(true);
        mText.setPrefRowCount(11);

        Button close = new Button("Close");
        close.setOnAction(e -> close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox buttons = new HBox(8, mStartButton, mStopButton, mProgressLabel);
        HBox bottom = new HBox(8, spacer, mUndoButton, mApplyButton, close);
        mStopButton.setDisable(true);
        mApplyButton.setDisable(true);
        mUndoButton.setDisable(true);
        mStartButton.setOnAction(e -> start());
        mStopButton.setOnAction(e -> {
            if(mComparison != null)
            {
                mComparison.cancel();
                mProgressLabel.setText("Stopping - putting your setting back...");
            }
        });
        mTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> updateApply());
        mApplyButton.setOnAction(e -> {
            GainComparison.Step selected = mTable.getSelectionModel().getSelectedItem();

            if(selected != null && mResult != null)
            {
                mPreviousIndex = mSteps.current();
                mSteps.apply(selected.index());
                mProgressLabel.setText("Applied " + selected.label() + " and saved.");
                LOG.info("Gain comparison [" + mTunerName + "]: applied " + mSteps.getControlName() + " " +
                    selected.label() + " (was " + mSteps.label(mPreviousIndex) + "), picked by: " +
                    (pickedBy(selected).isEmpty() ? "none" : pickedBy(selected)));
                mUndoButton.setText("Put Back " + mSteps.label(mPreviousIndex));
                mUndoButton.setDisable(false);
                updateApply();
            }
        });
        mUndoButton.setOnAction(e -> {
            if(mPreviousIndex >= 0)
            {
                mSteps.apply(mPreviousIndex);
                mProgressLabel.setText("Put back " + mSteps.label(mPreviousIndex) + " and saved.");
                LOG.info("Gain comparison [" + mTunerName + "]: put back " + mSteps.getControlName() + " " +
                    mSteps.label(mPreviousIndex));
                mUndoButton.setDisable(true);
                updateApply();
            }
        });
        setOnHidden(e -> {
            if(mComparison != null)
            {
                mComparison.cancel();
            }
        });

        VBox content = new VBox(10, intro, buttons, mTable, mText, bottom);
        content.setPadding(new Insets(10));
        setScene(new Scene(content, 1120, 760));
    }

    private void updateApply()
    {
        GainComparison.Step selected = mTable.getSelectionModel().getSelectedItem();
        mApplyButton.setDisable(mResult == null || selected == null || selected.index() == mSteps.current());
    }

    private void addColumn(String title, Function<GainComparison.Step,String> value)
    {
        TableColumn<GainComparison.Step,String> column = new TableColumn<>(title);
        column.setCellValueFactory(cell -> new SimpleStringProperty(value.apply(cell.getValue())));
        column.setSortable(false);
        mTable.getColumns().add(column);
    }

    private static String format(double value, String format)
    {
        return Double.isNaN(value) ? "-" : String.format(format, value);
    }

    private static String worstRatio(GainComparison.Step step)
    {
        if(step.optimizer() == null || step.optimizer().ratios().isEmpty())
        {
            return "-";
        }

        double worst = Double.POSITIVE_INFINITY;

        for(double ratio : step.optimizer().ratios().values())
        {
            if(!Double.isFinite(ratio))
            {
                return "-";
            }

            worst = Math.min(worst, ratio);
        }

        return String.format("%.1f dB", worst) + (step.optimizer().overloaded() ? " (overload)" : "");
    }

    private String messageRates(GainComparison.Step step)
    {
        List<String> counted = mResult != null ? mResult.countedChannels() : List.of();
        StringBuilder sb = new StringBuilder();

        for(Map.Entry<String,Double> entry : step.messageRates().entrySet())
        {
            //While the sweep runs every channel that decoded anything is shown; afterwards the counted ones
            if(mResult != null ? counted.contains(entry.getKey()) : entry.getValue() > 0)
            {
                sb.append(sb.isEmpty() ? "" : ", ").append(String.format("%.1f", entry.getValue()));
            }
        }

        return sb.isEmpty() ? "-" : sb.toString();
    }

    private String decoding(GainComparison.Step step)
    {
        if(mResult == null)
        {
            return "";
        }

        double share = GainComparison.decodeShare(mResult.context(), step);
        return Double.isNaN(share) ? "-" : String.format("%.0f%%", 100.0 * share);
    }

    private String pickedBy(GainComparison.Step step)
    {
        if(mResult == null)
        {
            return "";
        }

        StringBuilder sb = new StringBuilder();

        for(GainComparison.Pick pick : mResult.picks())
        {
            if(pick.index() == step.index())
            {
                sb.append(sb.isEmpty() ? "" : ", ").append(pick.name());
            }
        }

        return sb.toString();
    }

    /**
     * The standard channels running on the tuner, whose decoded messages are counted.
     */
    private List<GainComparison.MessageSource> findSources(TunerController controller)
    {
        List<GainComparison.MessageSource> sources = new ArrayList<>();
        ChannelProcessingManager manager = mChannels.get();

        if(manager == null)
        {
            return sources;
        }

        for(Map.Entry<Channel,ProcessingChain> entry : manager.getProcessingChains().entrySet())
        {
            Channel channel = entry.getKey();
            ProcessingChain chain = entry.getValue();

            if(channel.isStandardChannel() && chain.getSource() instanceof TunerChannelSource source &&
                source.getNoiseFloorEstimator() == controller.getNoiseFloorEstimator())
            {
                String name = channel.getName();
                long frequency = source.getActiveTunerChannel() != null ?
                    source.getActiveTunerChannel().getFrequency() : 0;
                sources.add(new GainComparison.MessageSource()
                {
                    @Override
                    public String name()
                    {
                        return name;
                    }

                    @Override
                    public long frequency()
                    {
                        return frequency;
                    }

                    @Override
                    public void addListener(Listener<IMessage> listener)
                    {
                        chain.addMessageListener(listener);
                    }

                    @Override
                    public void removeListener(Listener<IMessage> listener)
                    {
                        chain.removeMessageListener(listener);
                    }
                });
            }
        }

        return sources;
    }

    private void start()
    {
        TunerController controller = mTuner.getTunerController();

        if(controller.getSignalMonitor().getRecentReading().samplesChecked() == 0)
        {
            mText.setText("The tuner isn't receiving, so there is nothing to measure.  A tuner only runs while it " +
                "has a channel: start a channel on this tuner, then run the comparison.");
            return;
        }

        if(!mSteps.isAvailable())
        {
            mText.setText(mSteps.getUnavailableReason());
            return;
        }

        if(controller.getSignalMonitor().isIntensive())
        {
            mText.setText("A gain check is already running on this tuner.");
            return;
        }

        mOriginalIndex = mSteps.current();
        mHistory = controller.getSignalMonitor().getHistory();
        mRows.clear();
        mMeasured = new ArrayList<>();
        mResult = null;
        mText.setText("");
        mStartButton.setDisable(true);
        mStopButton.setDisable(false);
        mApplyButton.setDisable(true);
        mProgressLabel.setText("Looking for a control channel...");
        List<GainComparison.MessageSource> sources = findSources(controller);
        GainLadder ladder = controller.getGainLadder();
        List<GainCheckReference.Candidate> candidates = GainCheckReference.find(mChannels.get(),
            controller.getNoiseFloorEstimator());
        mControlNames = new ArrayList<>();

        for(GainCheckReference.Candidate candidate : candidates)
        {
            mControlNames.add(candidate.name());
        }

        mFrequencies = new java.util.HashMap<>();

        for(GainComparison.MessageSource source : sources)
        {
            if(source.frequency() > 0)
            {
                mFrequencies.put(source.name(), source.frequency());
            }
        }

        GainComparison comparison = new GainComparison(mSteps, controller.getNoiseFloorEstimator(),
            controller.getSignalMonitor(), candidates, () -> mTuner.getChannelSourceManager().getTunerChannels(),
            () -> ladder != null ? ladder.getOverloadCount() : 0, sources);
        mComparison = comparison;
        StringBuilder names = new StringBuilder();

        for(GainComparison.MessageSource source : sources)
        {
            names.append(names.isEmpty() ? "" : ", ").append(source.name());
        }

        LOG.info("Gain comparison [" + mTunerName + "]: started, " + mSteps.getControlName() + " " +
            mSteps.label(mOriginalIndex) + ", " + mSteps.count() + " settings, channels on this tuner: " +
            (names.isEmpty() ? "none" : names));

        Thread thread = new Thread(() -> {
            List<GainComparison.Step> steps = new ArrayList<>();
            String error = null;
            //As Optimize Gain does: keep multi-frequency channels on their frequency, since their decoders lose sync
            //at low gain and would rotate away, and keep the tuner's center frequency
            controller.setChannelRotationHeld(true);
            controller.setFrequencyHeld(true);

            try
            {
                steps = comparison.run(new GainComparison.ProgressListener()
                {
                    @Override
                    public void stepStarted(int step, int of, String label)
                    {
                        Platform.runLater(() -> mProgressLabel.setText("Measuring " + label + " (" + step + " of " +
                            of + ")..."));
                    }

                    @Override
                    public void stepMeasured(GainComparison.Step step)
                    {
                        Platform.runLater(() -> {
                            mMeasured.add(step);
                            mRows.add(step);
                        });
                    }
                });
            }
            catch(Exception e)
            {
                LOG.error("Gain comparison [" + mTunerName + "] failed", e);
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            finally
            {
                controller.setFrequencyHeld(false);
                controller.setChannelRotationHeld(false);
            }

            List<GainComparison.Step> finalSteps = steps;
            String finalError = error;
            Platform.runLater(() -> finished(comparison, finalSteps, finalError));
        }, "sdrtrunk gain comparison");
        thread.setDaemon(true);
        thread.start();
    }

    private void finished(GainComparison comparison, List<GainComparison.Step> steps, String error)
    {
        mStartButton.setDisable(false);
        mStopButton.setDisable(true);
        boolean cancelled = comparison.isCancelled();
        mProgressLabel.setText((cancelled ? "Stopped" : "Done") + " - your setting " +
            mSteps.label(mSteps.current()) + " is back.");

        if(error != null)
        {
            mText.setText("The gain comparison failed: " + error);
            return;
        }

        if(cancelled)
        {
            mText.setText("Stopped before the end.  Start it again for a comparison.");
            LOG.info("Gain comparison [" + mTunerName + "]: stopped before the end");
            return;
        }

        String reference = comparison.getReference() != null ? comparison.getReference().name() : null;
        mMeasured = new ArrayList<>(steps);
        mResult = GainComparison.compare(steps, mOriginalIndex, mHistory, reference, comparison.getSurvivors(),
            mControlNames, mFrequencies);
        mTable.refresh();
        updateApply();
        StringBuilder sb = new StringBuilder();
        GainComparison.Step own = mResult.step(mOriginalIndex);

        if(own != null)
        {
            sb.append("YOUR SETTING: ").append(own.label()).append(" - ")
                .append(GainComparison.score(mResult.context(), own, mResult.floorIndex()).describe()).append("\n\n");
        }

        for(GainComparison.Pick pick : mResult.picks())
        {
            GainComparison.Step step = mResult.step(pick.index());
            sb.append(pick.name().toUpperCase()).append(": ").append(step != null ? step.label() : "no pick");

            if(step != null)
            {
                sb.append(" - ").append(mResult.score(pick).describe());
            }

            sb.append("\n").append(pick.explanation()).append("\n\n");
        }

        sb.append("Channels counted for decoding: ").append(mResult.countedChannels().isEmpty() ? "none" :
            String.join(", ", mResult.countedChannels())).append(".  Control channel for the Gain Check: ")
            .append(reference != null ? reference : "none").append(".");
        mText.setText(sb.toString());
        mText.positionCaret(0);
        LOG.info("Gain comparison [" + mTunerName + "]: gaintest-2, control channel for the Gain Check: " +
            (reference != null ? reference : "none") + ", control channels by decoder: " +
            (mControlNames.isEmpty() ? "none" : String.join(", ", mControlNames)) + GainComparison.describe(mResult));
    }
}
