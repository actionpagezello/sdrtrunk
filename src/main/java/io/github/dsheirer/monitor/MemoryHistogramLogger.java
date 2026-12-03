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

import io.github.dsheirer.util.ThreadPool;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.management.MBeanOperationInfo;
import javax.management.ObjectName;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AP-fork diagnostic: logs what is occupying the Java heap, so that a memory leak on a machine in the field can be
 * identified from its application log.
 *
 * Every report asks the JVM for its class histogram (the same data as 'jcmd GC.class_histogram'), which counts only
 * objects that are still in use, and logs the classes using the most memory, the classes that grew the most since the
 * previous report, and the sdrtrunk classes with the most instances.  Taking the histogram runs a full garbage
 * collection, which pauses the application briefly, so reports are spaced well apart.
 */
public class MemoryHistogramLogger
{
    private static final Logger LOGGER = LoggerFactory.getLogger(MemoryHistogramLogger.class);
    public static final long FIRST_REPORT_MINUTES = 5;
    public static final long REPORT_INTERVAL_MINUTES = 30;
    private static final int LARGEST_COUNT = 20;
    private static final int GROWTH_COUNT = 20;
    private static final int APPLICATION_COUNT = 25;
    private static final String[] APPLICATION_PACKAGES = {"io.github.dsheirer.", "jmbe."};
    private static final String DIAGNOSTIC_COMMAND = "com.sun.management:type=DiagnosticCommand";
    private static final String HISTOGRAM_OPERATION = "gcClassHistogram";
    //Example:    1:        123456       7890123  [B (java.base@27.0.1)
    private static final Pattern ROW = Pattern.compile("^\\s*\\d+:\\s+(\\d+)\\s+(\\d+)\\s+(\\S+).*$");

    private static final MemoryHistogramLogger INSTANCE = new MemoryHistogramLogger();
    private ScheduledFuture<?> mHandle;
    private Map<String,Entry> mPrevious;
    private long mPreviousTimestamp;
    private boolean mUnavailableLogged;

    /**
     * Memory used by the instances of one class.
     * @param className in readable form
     * @param instances count
     * @param bytes used by those instances
     */
    public record Entry(String className, long instances, long bytes) {}

    /**
     * Turns the application's memory report on or off (Settings > Diagnostics).  Off, the default, nothing is
     * scheduled and nothing is logged.  On, the first report follows FIRST_REPORT_MINUTES later.
     * @param enabled true to start the periodic reports, false to stop them
     */
    public static void setEnabled(boolean enabled)
    {
        synchronized(INSTANCE)
        {
            if(enabled)
            {
                if(INSTANCE.mHandle == null)
                {
                    INSTANCE.start();
                }
            }
            else if(INSTANCE.mHandle != null)
            {
                INSTANCE.stop();
                LOGGER.info("Memory diagnostic disabled");
            }
        }
    }

    /**
     * @return true while the application's periodic reports are scheduled
     */
    public static boolean isEnabled()
    {
        synchronized(INSTANCE)
        {
            return INSTANCE.mHandle != null;
        }
    }

    /**
     * Starts the periodic reports.
     */
    public void start()
    {
        stop();
        mUnavailableLogged = false;
        String problem = unavailableReason();

        if(problem != null)
        {
            mUnavailableLogged = true;
            LOGGER.warn("Memory diagnostic unavailable - no reports will be logged: " + problem);
            return;
        }

        LOGGER.info("Memory diagnostic enabled and available - heap contents are logged " + FIRST_REPORT_MINUTES +
            " minutes after start and then every " + REPORT_INTERVAL_MINUTES + " minutes");
        mHandle = ThreadPool.SCHEDULED.scheduleAtFixedRate(this::report, FIRST_REPORT_MINUTES,
            REPORT_INTERVAL_MINUTES, TimeUnit.MINUTES);
    }

    /**
     * Stops the periodic reports.
     */
    public void stop()
    {
        if(mHandle != null)
        {
            mHandle.cancel(false);
            mHandle = null;
        }

        mPrevious = null;
    }

    /**
     * Takes a histogram and logs the report.  Never throws: a failure is logged once and later reports are skipped.
     */
    private void report()
    {
        if(mUnavailableLogged)
        {
            return;
        }

        try
        {
            long start = System.currentTimeMillis();
            List<Entry> entries = parse(histogram());
            long elapsed = System.currentTimeMillis() - start;

            if(entries.isEmpty())
            {
                throw new IllegalStateException("the JVM returned an empty class histogram");
            }

            double minutes = mPrevious == null ? 0.0 : (start - mPreviousTimestamp) / 60000.0;
            LOGGER.info(format(entries, mPrevious, minutes, elapsed));

            Map<String,Entry> previous = new HashMap<>();

            for(Entry entry: entries)
            {
                previous.put(entry.className(), entry);
            }

            mPrevious = previous;
            mPreviousTimestamp = start;
        }
        catch(Throwable t)
        {
            mUnavailableLogged = true;
            LOGGER.warn("Memory diagnostic unavailable - no further reports will be attempted: " + describe(t));
        }
    }

    /**
     * Checks, without taking a histogram, that the JVM offers the class histogram command.  A runtime image linked
     * without the jdk.jfr module offers only one diagnostic command and not this one.
     * @return null when the command is available, otherwise the reason that it is not
     */
    static String unavailableReason()
    {
        try
        {
            ObjectName name = new ObjectName(DIAGNOSTIC_COMMAND);
            StringBuilder offered = new StringBuilder();

            for(MBeanOperationInfo operation: ManagementFactory.getPlatformMBeanServer().getMBeanInfo(name)
                .getOperations())
            {
                if(HISTOGRAM_OPERATION.equals(operation.getName()))
                {
                    return null;
                }

                offered.append(offered.length() == 0 ? "" : ", ").append(operation.getName());
            }

            return "this Java runtime does not offer the " + HISTOGRAM_OPERATION + " diagnostic command (it offers: " +
                (offered.length() == 0 ? "none" : offered) + ")";
        }
        catch(Throwable t)
        {
            return describe(t);
        }
    }

    /**
     * An exception with its causes, on one line.
     */
    static String describe(Throwable throwable)
    {
        StringBuilder sb = new StringBuilder(String.valueOf(throwable));

        for(Throwable cause = throwable.getCause(); cause != null && cause != cause.getCause();
            cause = cause.getCause())
        {
            sb.append(" - caused by ").append(cause);
        }

        return sb.toString();
    }

    /**
     * Asks the JVM for the class histogram of live objects.
     * @return histogram text, one class per line
     * @throws Exception if the JVM's diagnostic command interface isn't available
     */
    static String histogram() throws Exception
    {
        ObjectName name = new ObjectName(DIAGNOSTIC_COMMAND);
        Object result = ManagementFactory.getPlatformMBeanServer().invoke(name, HISTOGRAM_OPERATION,
            new Object[]{null}, new String[]{String[].class.getName()});
        return result == null ? "" : result.toString();
    }

    /**
     * Parses the JVM's class histogram text.
     * @param histogram text
     * @return an entry for each class row; other lines are ignored
     */
    static List<Entry> parse(String histogram)
    {
        List<Entry> entries = new ArrayList<>();

        if(histogram != null)
        {
            for(String line: histogram.split("\\R"))
            {
                Matcher matcher = ROW.matcher(line);

                if(matcher.matches())
                {
                    try
                    {
                        entries.add(new Entry(readable(matcher.group(3)), Long.parseLong(matcher.group(1)),
                            Long.parseLong(matcher.group(2))));
                    }
                    catch(NumberFormatException nfe)
                    {
                        //Ignore a row that can't be read
                    }
                }
            }
        }

        return entries;
    }

    /**
     * Converts a JVM class descriptor to a readable name: [F is float[] and [Ljava.lang.String; is java.lang.String[].
     * @param name from the histogram
     * @return readable name
     */
    static String readable(String name)
    {
        int dimensions = 0;

        while(dimensions < name.length() && name.charAt(dimensions) == '[')
        {
            dimensions++;
        }

        if(dimensions == 0)
        {
            return name;
        }

        String element = name.substring(dimensions);
        String base = switch(element)
        {
            case "B" -> "byte";
            case "C" -> "char";
            case "D" -> "double";
            case "F" -> "float";
            case "I" -> "int";
            case "J" -> "long";
            case "S" -> "short";
            case "Z" -> "boolean";
            default -> element.startsWith("L") && element.endsWith(";") ?
                element.substring(1, element.length() - 1) : element;
        };

        return base + "[]".repeat(dimensions);
    }

    /**
     * Formats the report.
     * @param entries from this histogram
     * @param previous entries of the previous report by class name, or null for the first report
     * @param minutes since the previous report
     * @param elapsed milliseconds the histogram took, which is about how long the application was paused
     * @return report text
     */
    static String format(List<Entry> entries, Map<String,Entry> previous, double minutes, long elapsed)
    {
        long totalBytes = 0;
        long totalInstances = 0;

        for(Entry entry: entries)
        {
            totalBytes += entry.bytes();
            totalInstances += entry.instances();
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Memory diagnostic - in use after a full collection: ").append(megabytes(totalBytes))
            .append(" in ").append(totalInstances).append(" objects of ").append(entries.size())
            .append(" classes (took ").append(elapsed).append(" ms)");

        if(previous != null)
        {
            long previousBytes = 0;

            for(Entry entry: previous.values())
            {
                previousBytes += entry.bytes();
            }

            sb.append(" - change over the last ").append(String.format("%.0f", minutes)).append(" minutes: ")
                .append(signedMegabytes(totalBytes - previousBytes));
        }

        sb.append("\n  LARGEST CLASSES BY MEMORY");
        List<Entry> largest = new ArrayList<>(entries);
        largest.sort(Comparator.comparingLong(Entry::bytes).reversed());
        appendRows(sb, largest, previous, LARGEST_COUNT);

        if(previous != null)
        {
            sb.append("\n  CLASSES THAT GREW THE MOST SINCE THE PREVIOUS REPORT");
            List<Entry> growth = new ArrayList<>(entries);
            growth.sort(Comparator.comparingLong((Entry entry) -> bytesChange(entry, previous)).reversed());
            growth.removeIf(entry -> bytesChange(entry, previous) <= 0);
            appendRows(sb, growth, previous, GROWTH_COUNT);
        }

        sb.append("\n  SDRTRUNK CLASSES WITH THE MOST INSTANCES");
        List<Entry> application = new ArrayList<>();

        for(Entry entry: entries)
        {
            for(String prefix: APPLICATION_PACKAGES)
            {
                if(entry.className().startsWith(prefix))
                {
                    application.add(entry);
                    break;
                }
            }
        }

        application.sort(Comparator.comparingLong(Entry::instances).reversed());
        appendRows(sb, application, previous, APPLICATION_COUNT);
        return sb.toString();
    }

    private static void appendRows(StringBuilder sb, List<Entry> entries, Map<String,Entry> previous, int limit)
    {
        if(entries.isEmpty())
        {
            sb.append("\n    (none)");
            return;
        }

        for(int i = 0; i < entries.size() && i < limit; i++)
        {
            Entry entry = entries.get(i);
            sb.append(String.format("%n    %10s %12d instances", megabytes(entry.bytes()), entry.instances()));

            if(previous != null)
            {
                Entry before = previous.get(entry.className());
                long instancesChange = entry.instances() - (before == null ? 0 : before.instances());
                sb.append(String.format("  change %10s %+12d", signedMegabytes(bytesChange(entry, previous)),
                    instancesChange));
            }

            sb.append("  ").append(entry.className());
        }
    }

    private static long bytesChange(Entry entry, Map<String,Entry> previous)
    {
        Entry before = previous.get(entry.className());
        return entry.bytes() - (before == null ? 0 : before.bytes());
    }

    private static String megabytes(long bytes)
    {
        return String.format("%.1f MB", bytes / 1048576.0);
    }

    private static String signedMegabytes(long bytes)
    {
        return String.format("%+.1f MB", bytes / 1048576.0);
    }
}
