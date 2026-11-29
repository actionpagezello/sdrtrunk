package io.github.dsheirer.gui.nowplaying;

import io.github.dsheirer.channel.metadata.ChannelMetadata;
import io.github.dsheirer.identifier.IdentifierUpdateNotification;
import io.github.dsheirer.identifier.configuration.ChannelNameConfigurationIdentifier;
import java.util.Comparator;
import java.util.List;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.SortedList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AP-fork: the Now Playing channel table keeps its sort when the channel name arrives after the row was added.
 */
public class ChannelMetadataViewSortTest
{
    private static final Comparator<ChannelMetadataView.Row> BY_CHANNEL_NAME = Comparator.comparing(
        row -> row.getChannelMetadata().getChannelNameConfigurationIdentifier() != null ?
            row.getChannelMetadata().getChannelNameConfigurationIdentifier().getValue() : null,
        Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));

    private static ChannelMetadataView.Row row()
    {
        return new ChannelMetadataView.Row(new ChannelMetadata(null));
    }

    private static void name(ChannelMetadataView.Row row, String name)
    {
        row.getChannelMetadata().receive(new IdentifierUpdateNotification(
            ChannelNameConfigurationIdentifier.create(name), IdentifierUpdateNotification.Operation.ADD, 0));
        row.refresh();
    }

    private static List<String> names(List<ChannelMetadataView.Row> rows)
    {
        return rows.stream().map(row -> row.getChannelMetadata().getChannelNameConfigurationIdentifier().getValue())
            .toList();
    }

    @Test
    public void rowsSortWhenTheChannelNameArrivesAfterTheRow()
    {
        ObservableList<ChannelMetadataView.Row> rows = ChannelMetadataView.createRows();
        SortedList<ChannelMetadataView.Row> sorted = new SortedList<>(rows, BY_CHANNEL_NAME);

        ChannelMetadataView.Row first = row();
        ChannelMetadataView.Row second = row();
        ChannelMetadataView.Row third = row();
        rows.addAll(first, second, third);

        name(first, "Somerville Fire");
        name(second, "brookline Fire");
        name(third, "Medford Police");

        assertEquals(List.of("brookline Fire", "Medford Police", "Somerville Fire"), names(sorted));
    }

    @Test
    public void plainListLeavesTheRowsInStartOrder()
    {
        //The fault this guards against: without the row change report the sorted list is not told to sort again
        ObservableList<ChannelMetadataView.Row> rows = FXCollections.observableArrayList();
        SortedList<ChannelMetadataView.Row> sorted = new SortedList<>(rows, BY_CHANNEL_NAME);

        ChannelMetadataView.Row first = row();
        ChannelMetadataView.Row second = row();
        rows.addAll(first, second);

        name(first, "Somerville Fire");
        name(second, "Brookline Fire");

        assertEquals(List.of("Somerville Fire", "Brookline Fire"), names(sorted));
    }
}
