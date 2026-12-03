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

package io.github.dsheirer.monitor;

import io.github.dsheirer.monitor.MemoryHistogramLogger.Entry;
import io.github.dsheirer.settings.diagnostics.DiagnosticsCategory;
import io.github.dsheirer.settings.diagnostics.LogLevelController;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MemoryHistogramLoggerTest
{
    private static final String SAMPLE = """
         num     #instances         #bytes  class name (module)
        -------------------------------------------------------
           1:         20000     2097152000  [F
           2:        150000       12000000  [B (java.base@27.0.1)
           3:         40000        1280000  io.github.dsheirer.audio.AudioSegment
           4:           900          64800  [Ljava.lang.Object; (java.base@27.0.1)
           5:            12            288  io.github.dsheirer.source.tuner.Tuner
        Total        210912     2110496288
        """;

    @Test
    void parseReadsClassRowsOnly()
    {
        List<Entry> entries = MemoryHistogramLogger.parse(SAMPLE);
        assertEquals(5, entries.size());
        assertEquals(new Entry("float[]", 20000, 2097152000L), entries.get(0));
        assertEquals(new Entry("byte[]", 150000, 12000000), entries.get(1));
        assertEquals("io.github.dsheirer.audio.AudioSegment", entries.get(2).className());
        assertEquals("java.lang.Object[]", entries.get(3).className());
    }

    @Test
    void parseOfNothingIsEmpty()
    {
        assertTrue(MemoryHistogramLogger.parse(null).isEmpty());
        assertTrue(MemoryHistogramLogger.parse("").isEmpty());
        assertTrue(MemoryHistogramLogger.parse("no histogram here\nTotal 1 2").isEmpty());
    }

    @Test
    void readableNames()
    {
        assertEquals("float[]", MemoryHistogramLogger.readable("[F"));
        assertEquals("float[][]", MemoryHistogramLogger.readable("[[F"));
        assertEquals("java.lang.String[]", MemoryHistogramLogger.readable("[Ljava.lang.String;"));
        assertEquals("java.lang.String", MemoryHistogramLogger.readable("java.lang.String"));
    }

    @Test
    void firstReportHasNoGrowthSection()
    {
        String report = MemoryHistogramLogger.format(MemoryHistogramLogger.parse(SAMPLE), null, 0.0, 250);
        assertTrue(report.contains("2012.7 MB in 210912 objects of 5 classes"), report);
        assertTrue(report.contains("LARGEST CLASSES BY MEMORY"), report);
        assertFalse(report.contains("GREW THE MOST"), report);
        assertTrue(report.contains("SDRTRUNK CLASSES WITH THE MOST INSTANCES"), report);
        //The largest class is listed first
        assertTrue(report.indexOf("float[]") < report.indexOf("byte[]"), report);
    }

    @Test
    void laterReportShowsWhatGrew()
    {
        Map<String,Entry> previous = new HashMap<>();
        previous.put("float[]", new Entry("float[]", 10000, 1048576000L));
        previous.put("byte[]", new Entry("byte[]", 150000, 12000000));
        previous.put("io.github.dsheirer.audio.AudioSegment",
            new Entry("io.github.dsheirer.audio.AudioSegment", 20000, 640000));

        String report = MemoryHistogramLogger.format(MemoryHistogramLogger.parse(SAMPLE), previous, 30.0, 250);
        assertTrue(report.contains("change over the last 30 minutes: +1000.7 MB"), report);

        String growth = report.substring(report.indexOf("GREW THE MOST"), report.indexOf("SDRTRUNK CLASSES"));
        assertTrue(growth.contains("float[]"), growth);
        assertTrue(growth.contains("+10000"), growth);
        assertTrue(growth.contains("io.github.dsheirer.audio.AudioSegment"), growth);
        //A class that did not grow is not listed as growth
        assertFalse(growth.contains("byte[]"), growth);
        //A class that is new since the previous report counts from zero
        assertTrue(growth.contains("io.github.dsheirer.source.tuner.Tuner"), growth);
    }

    @Test
    void sdrtrunkClassesAreOrderedByInstances()
    {
        String report = MemoryHistogramLogger.format(MemoryHistogramLogger.parse(SAMPLE), null, 0.0, 250);
        String application = report.substring(report.indexOf("SDRTRUNK CLASSES"));
        assertTrue(application.indexOf("AudioSegment") < application.indexOf("tuner.Tuner"), application);
        assertFalse(application.contains("float[]"), application);
    }

    @Test
    void commandIsAvailableOnAFullJdk()
    {
        assertNull(MemoryHistogramLogger.unavailableReason());
    }

    @Test
    void describeIncludesTheCauses()
    {
        Exception exception = new IllegalStateException("outer", new NoSuchMethodException("inner"));
        String described = MemoryHistogramLogger.describe(exception);
        assertTrue(described.contains("outer"), described);
        assertTrue(described.contains("caused by java.lang.NoSuchMethodException: inner"), described);
    }

    @Test
    void liveHistogramIsAvailableAndParses() throws Exception
    {
        List<Entry> entries = MemoryHistogramLogger.parse(MemoryHistogramLogger.histogram());
        assertTrue(entries.size() > 50, "classes in the live histogram: " + entries.size());
        assertTrue(entries.stream().anyMatch(entry -> entry.className().equals("java.lang.String")));
        assertTrue(entries.stream().anyMatch(entry -> entry.className().equals("byte[]")));
    }

    @Test
    void theReportIsOffUntilSwitchedOnAndStopsWhenSwitchedOff()
    {
        assertFalse(MemoryHistogramLogger.isEnabled(), "Nothing is scheduled by default");
        MemoryHistogramLogger.setEnabled(true);

        try
        {
            assertTrue(MemoryHistogramLogger.isEnabled());
            MemoryHistogramLogger.setEnabled(true);
            assertTrue(MemoryHistogramLogger.isEnabled());
        }
        finally
        {
            MemoryHistogramLogger.setEnabled(false);
        }

        assertFalse(MemoryHistogramLogger.isEnabled());
    }

    @Test
    void theDiagnosticsSwitchStartsAndStopsTheReportInsteadOfChangingALogLevel()
    {
        LogLevelController.apply(DiagnosticsCategory.MEMORY_REPORT, true);

        try
        {
            assertTrue(MemoryHistogramLogger.isEnabled());
        }
        finally
        {
            LogLevelController.apply(DiagnosticsCategory.MEMORY_REPORT, false);
        }

        assertFalse(MemoryHistogramLogger.isEnabled());
    }
}
