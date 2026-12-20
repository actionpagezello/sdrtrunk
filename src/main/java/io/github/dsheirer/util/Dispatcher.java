/*
 * *****************************************************************************
 * Copyright (C) 2014-2025 Dennis Sheirer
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
package io.github.dsheirer.util;

import io.github.dsheirer.controller.NamingThreadFactory;
import io.github.dsheirer.sample.Listener;
import io.github.dsheirer.source.heartbeat.HeartbeatManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedTransferQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;
import java.util.function.ToLongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Threaded scheduled processor for receiving elements from a separate producer thread and forwarding those buffers to a
 * registered listener on this consumer/dispatcher thread.  Internally uses a single-thread thread pool to effect a
 * timer-based interval for processing to avoid excessive context switching inherent in a blocking queue.  Sizes the
 * thread pool to a single thread to ensure Garbage Collector can efficiently clean objects created on the thread.
 *
 * The queue is bounded.  When the consumer cannot keep pace with the producer, the oldest queued elements are discarded
 * so that the queue cannot grow without limit.  This matters because producers here are USB transfer callback threads
 * that never block: without a bound, a consumer stall converts directly into unbounded heap growth, and because queued
 * elements are strongly reachable they are live objects that the garbage collector cannot reclaim.  Dropping the oldest
 * elements is the correct policy for real-time DSP, where the newest samples are the useful ones.
 *
 * AP-fork (1.0.0-ap-9): a dispatcher can instead be bounded by the total weight of its queued elements (upstream
 * #2672), for elements whose sizes vary widely - the polyphase channelizer weighs tuner buffers by sample count so that
 * every tuner gets the same duration of queue.  Weight-bounded queues follow upstream: an element that would take the
 * queue past its maximum weight is refused (unless nothing is queued), and elements keep their weight until the
 * listener has processed them.  Count-bounded queues keep the fork's discard-oldest policy above.
 *
 * Upstream #3038 (Survey): a producer on a lossless thread (see setLosslessThread), e.g. a recording replayed as fast as
 * possible, waits for room instead of having elements dropped.  A dispatcher that receives an element from a lossless
 * producer makes its own thread lossless until it restarts, so the whole processing chain fed by the lossless producer
 * runs at the speed of its slowest consumer and loses nothing.  AP-fork (1.1.0-ap-5): the fork's own queue and bounds
 * are kept, and the lossless path is added beside them, so every other producer queues exactly as before.
 */
public class Dispatcher<E> implements Listener<E>
{
    private final static Logger mLog = LoggerFactory.getLogger(Dispatcher.class);

    /**
     * Default maximum queue size, used by constructors that do not specify one.  Callers that know their element size
     * or production rate should specify a bound derived from those values instead of relying on this.
     */
    public static final int DEFAULT_MAX_QUEUE_SIZE = 500;

    /**
     * Minimum interval between queue overflow log messages, so that a sustained overflow does not itself flood the log.
     */
    private static final long DROP_LOG_INTERVAL_MS = 10_000;

    /**
     * Queue occupancy, as a fraction of capacity, below which an overflow episode is considered recovered.
     */
    private static final double RECOVERY_THRESHOLD = 0.25;

    /**
     * Upstream #3038: longest wait of a lossless producer for room in the queue, before it drops the element anyway,
     * e.g. when the consumer thread is stuck
     */
    private static final long LOSSLESS_WAIT_LIMIT_MILLISECONDS = 30000;
    private static final long LOSSLESS_WAIT_NANOSECONDS = 500_000;

    /**
     * Upstream #3038: elements that a lossless producer queues before it waits, when the queue allows more.  A lossless
     * producer keeps the queues full, so they are kept short enough to keep the consumer busy without filling memory.
     */
    private static final int LOSSLESS_QUEUE_LIMIT = 10;

    /**
     * Upstream #3038: share of a weighted queue's maximum weight that a lossless producer fills before it waits
     */
    private static final int LOSSLESS_WEIGHT_DIVISOR = 4;
    private static final ThreadLocal<Boolean> LOSSLESS = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private final LinkedTransferQueue<E> mQueue = new LinkedTransferQueue<>();
    private Listener<E> mListener;
    private final AtomicBoolean mRunning = new AtomicBoolean();
    private String mThreadName;
    private ScheduledExecutorService mExecutorService;
    private ScheduledFuture<?> mScheduledFuture;
    private final long mInterval;
    private HeartbeatManager mHeartbeatManager;

    /**
     * Maximum number of elements the queue may hold before the oldest are discarded.
     *
     * Not final: a tuner's sample rate - and therefore its buffer rate - is often not known when the owning component
     * is constructed, so the bound has to be re-derived once the rate arrives.  See setMaxQueueSize().
     */
    private volatile int mMaxQueueSize;

    /**
     * Running count of queued elements.  Maintained separately because LinkedTransferQueue.size() is O(n) and would
     * itself become a hotspot under exactly the backlog conditions this bound exists to handle.
     */
    private final AtomicInteger mQueueSize = new AtomicInteger();

    /**
     * Cumulative count of elements discarded due to queue overflow.
     */
    private final AtomicLong mDropCount = new AtomicLong();

    /**
     * Reused drain target.  Accessed only from the processor thread.  Reused rather than reallocated so that a
     * backlogged queue is not copied into a freshly allocated list on every processing interval.
     */
    private final List<E> mDrainList;

    /**
     * AP-fork (1.0.0-ap-9, upstream #2672): weigher for a weight-bounded queue, or null for a count-bounded queue.
     */
    private final ToLongFunction<E> mWeigher;
    private volatile long mMaximumQueuedWeight = Long.MAX_VALUE;
    private final AtomicLong mQueuedWeight = new AtomicLong();
    private volatile boolean mLossless;

    //Overflow reporting state.  Accessed only from the processor thread.
    private long mLastDropLogTimestamp;
    private long mDropCountAtLastLog;
    private boolean mDropEpisodeActive;

    /**
     * Constructs an instance of a Dispatcher with integrated heartbeat support.
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     * @param heartbeatManager to receive a heartbeat command at each processing interval.
     */
    public Dispatcher(String threadName, long interval, HeartbeatManager heartbeatManager)
    {
        this(threadName, interval, DEFAULT_MAX_QUEUE_SIZE, heartbeatManager);
    }

    /**
     * Constructs an instance of a Dispatcher with integrated heartbeat support and an explicit queue bound.
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     * @param maxQueueSize maximum queued elements before the oldest are discarded.
     * @param heartbeatManager to receive a heartbeat command at each processing interval.
     */
    public Dispatcher(String threadName, long interval, int maxQueueSize, HeartbeatManager heartbeatManager)
    {
        this(threadName, interval, maxQueueSize);
        mHeartbeatManager = heartbeatManager;
    }

    /**
     * Constructs an instance with upstream SDRTrunk's argument order (#2534).
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds
     * @param heartbeatManager to receive heartbeats
     * @param maxQueueSize maximum queued elements
     */
    public Dispatcher(String threadName, long interval, HeartbeatManager heartbeatManager, int maxQueueSize)
    {
        this(threadName, interval, maxQueueSize, heartbeatManager);
    }

    /**
     * Upstream #2833: constructs an instance from a bounded queue.  AP-fork: this dispatcher has its own bounded
     * queue, so only the capacity of the supplied queue is used.  The overlap-save channel source, which is the one
     * user of this constructor, queues with offer(), which refuses an element when the queue is full, as upstream's
     * does.  Unlike upstream's array queue, the fork's queue allocates a node for each element.
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     * @param heartbeatManager to receive a heartbeat command at each processing interval.
     * @param queue whose capacity bounds this dispatcher
     */
    public Dispatcher(String threadName, long interval, HeartbeatManager heartbeatManager, BlockingQueue<E> queue)
    {
        this(threadName, interval, queue.remainingCapacity() == Integer.MAX_VALUE ? DEFAULT_MAX_QUEUE_SIZE :
            Math.max(1, queue.remainingCapacity() + queue.size()), heartbeatManager);
    }

    /**
     * Constructs an instance
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     */
    public Dispatcher(String threadName, long interval)
    {
        this(threadName, interval, DEFAULT_MAX_QUEUE_SIZE);
    }

    /**
     * Constructs an instance with an explicit queue bound.
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     * @param maxQueueSize maximum queued elements before the oldest are discarded.  Must be greater than zero.
     */
    public Dispatcher(String threadName, long interval, int maxQueueSize)
    {
        if(maxQueueSize < 1)
        {
            throw new IllegalArgumentException("Max queue size must be greater than zero");
        }

        mThreadName = threadName;
        mInterval = interval;
        mMaxQueueSize = maxQueueSize;
        mDrainList = new ArrayList<>(Math.min(maxQueueSize, 1024));
        mWeigher = null;
    }

    /**
     * AP-fork (1.0.0-ap-9, upstream #2672): constructs an instance that is bounded by the total weight of the queued
     * elements instead of the element count, for when element sizes vary widely, for example sample buffers from
     * different tuners.  An element is refused when adding it would exceed the maximum weight, except when nothing is
     * queued, so that an element heavier than the maximum is still delivered.  Elements count toward the weight until
     * the listener has processed them.
     *
     * @param threadName to name the dispatcher thread
     * @param interval for processing each batch in milliseconds.
     * @param weigher to calculate the weight of each element, for example a sample count.
     * @param maximumQueuedWeight for the queued elements.
     */
    public Dispatcher(String threadName, long interval, ToLongFunction<E> weigher, long maximumQueuedWeight)
    {
        if(weigher == null)
        {
            throw new IllegalArgumentException("Weigher cannot be null");
        }

        mThreadName = threadName;
        mInterval = interval;
        mMaxQueueSize = Integer.MAX_VALUE;
        mDrainList = new ArrayList<>(1024);
        mWeigher = weigher;
        setMaximumQueuedWeight(maximumQueuedWeight);
    }

    /**
     * AP-fork (1.0.0-ap-9, upstream #2672): sets the maximum total weight of the queued elements, for a dispatcher
     * that was constructed with a weigher.  Safe to call while running.
     * @param maximumQueuedWeight for the queued elements, greater than zero.
     */
    public void setMaximumQueuedWeight(long maximumQueuedWeight)
    {
        if(maximumQueuedWeight <= 0)
        {
            throw new IllegalArgumentException("Maximum queued weight must be positive: " + maximumQueuedWeight);
        }

        long previous = mMaximumQueuedWeight;
        mMaximumQueuedWeight = maximumQueuedWeight;

        if(previous != Long.MAX_VALUE && previous != maximumQueuedWeight)
        {
            mLog.info("Dispatcher [{}] queue bound changed from [{}] to [{}]", mThreadName, previous,
                    maximumQueuedWeight);
        }
    }

    /**
     * Maximum total weight of queued elements, or Long.MAX_VALUE for a count-bounded dispatcher.
     */
    public long getMaximumQueuedWeight()
    {
        return mMaximumQueuedWeight;
    }

    /**
     * Total weight of the elements queued or being processed, zero for a count-bounded dispatcher.
     */
    public long getQueuedWeight()
    {
        return mQueuedWeight.get();
    }

    /**
     * Adds the element to a weight-bounded queue if its weight fits.  Returns false and counts a drop if it doesn't.
     */
    private boolean queueWeighted(E e)
    {
        long weight = mWeigher.applyAsLong(e);
        long queuedWeight = mQueuedWeight.addAndGet(weight);

        if(queuedWeight > mMaximumQueuedWeight && queuedWeight > weight)
        {
            mQueuedWeight.addAndGet(-weight);
            mDropCount.incrementAndGet();
            return false;
        }

        mQueue.add(e);
        mQueueSize.incrementAndGet();
        return true;
    }

    /**
     * Removes the weight of a processed element from the queued weight (weight-bounded queues only).
     */
    private void release(E element)
    {
        if(mWeigher != null)
        {
            mQueuedWeight.addAndGet(-mWeigher.applyAsLong(element));
        }
    }

    /**
     * Current number of elements awaiting processing.
     */
    public int getQueueSize()
    {
        return mQueueSize.get();
    }

    /**
     * Maximum number of elements this dispatcher will queue before discarding the oldest.
     */
    public int getMaxQueueSize()
    {
        return mMaxQueueSize;
    }

    /**
     * Updates the maximum queue size.  Safe to call while running.
     *
     * This exists because the correct bound usually depends on the producer's data rate, and that rate is frequently
     * unknown at construction time - a TunerController reports a sample rate of zero until the tuner is started and
     * applies one.  A bound derived at construction from a zero rate collapses to the floor, which starves the
     * consumer; callers must re-derive and set the bound once the real rate is known.
     *
     * @param maxQueueSize new bound, must be greater than zero.
     */
    public void setMaxQueueSize(int maxQueueSize)
    {
        if(maxQueueSize < 1)
        {
            throw new IllegalArgumentException("Max queue size must be greater than zero");
        }

        int previous = mMaxQueueSize;
        mMaxQueueSize = maxQueueSize;

        if(previous != maxQueueSize)
        {
            mLog.info("Dispatcher [{}] queue bound changed from [{}] to [{}] elements", mThreadName, previous,
                    maxQueueSize);
        }
    }

    /**
     * Cumulative count of elements discarded due to queue overflow since this dispatcher was constructed.
     */
    public long getDropCount()
    {
        return mDropCount.get();
    }

    /**
     * Sets the thread name.  If this dispatcher is already started, this has no effect.
     * @param threadName to use for this dispatcher.
     */
    public void setThreadName(String threadName)
    {
        mThreadName = threadName;
    }

    /**
     * Sets or changes the listener to receive buffers from this processor.
     * @param listener to receive buffers
     */
    public void setListener(Listener<E> listener)
    {
        mListener = listener;
    }

    /**
     * Queues the element only if there is room, without discarding older elements (upstream #2534).  Callers that
     * must drop whole groups of elements - the polyphase channelizer drops a full batch to keep its two-channel
     * synthesis block parity - use this instead of receive(), which discards the oldest elements.
     * @param e element to queue
     * @return true if the element was queued, or false if this dispatcher is stopped or its queue is full.
     */
    public boolean offer(E e)
    {
        if(!mRunning.get())
        {
            return false;
        }

        if(LOSSLESS.get())
        {
            return queueLossless(e);
        }

        if(mWeigher != null)
        {
            return queueWeighted(e);
        }

        if(mQueueSize.get() >= mMaxQueueSize)
        {
            mDropCount.incrementAndGet();
            return false;
        }

        mQueue.add(e);
        mQueueSize.incrementAndGet();
        return true;
    }

    /**
     * Primary input method for adding buffers to this processor.  Note: incoming buffers will be ignored if this
     * processor is in a stopped state.  You must invoke start() to allow incoming buffers and initiate buffer
     * processing.
     *
     * @param e to enqueue for distribution to a registered listener
     */
    public void receive(E e)
    {
        if(mRunning.get())
        {
            if(LOSSLESS.get())
            {
                queueLossless(e);
                return;
            }

            if(mWeigher != null)
            {
                queueWeighted(e);
                return;
            }

            mQueue.add(e);

            if(mQueueSize.incrementAndGet() > mMaxQueueSize)
            {
                int dropped = 0;

                //Discard oldest elements until back within the bound.  Note: the processor thread drains concurrently,
                //so poll() can legitimately return null here - stop if it does.
                while(mQueueSize.get() > mMaxQueueSize)
                {
                    if(mQueue.poll() != null)
                    {
                        mQueueSize.decrementAndGet();
                        dropped++;
                    }
                    else
                    {
                        break;
                    }
                }

                if(dropped > 0)
                {
                    mDropCount.addAndGet(dropped);
                }
            }
        }
    }

    /**
     * Upstream #3038: makes the calling thread a lossless producer, or an ordinary one: a lossless producer waits for
     * room in a full dispatcher queue instead of dropping the element, and the dispatchers that it feeds become
     * lossless producers for the dispatchers downstream.
     * @param lossless true for a lossless producer
     */
    public static void setLosslessThread(boolean lossless)
    {
        LOSSLESS.set(lossless);
    }

    /**
     * Upstream #3038: indicates if the calling thread is a lossless producer
     */
    public static boolean isLosslessThread()
    {
        return LOSSLESS.get();
    }

    /**
     * Upstream #3038: queues a lossless producer's element, waiting for room while this dispatcher runs, up to the wait
     * limit.  Nothing queued is discarded to make the room.
     * @return true if the element was queued
     */
    private boolean queueLossless(E e)
    {
        mLossless = true;

        if(enqueueLossless(e))
        {
            return true;
        }

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LOSSLESS_WAIT_LIMIT_MILLISECONDS);

        while(mRunning.get() && System.nanoTime() < deadline)
        {
            LockSupport.parkNanos(LOSSLESS_WAIT_NANOSECONDS);

            if(Thread.currentThread().isInterrupted())
            {
                return false;
            }

            if(enqueueLossless(e))
            {
                return true;
            }
        }

        //Stopped while waiting: the element isn't wanted, and isn't a drop
        if(mRunning.get())
        {
            mDropCount.incrementAndGet();
            mLog.warn("Dispatcher [" + mThreadName + "] lossless producer waited " + LOSSLESS_WAIT_LIMIT_MILLISECONDS +
                " ms for room in the queue - dropping the element");
        }

        return false;
    }

    /**
     * Upstream #3038: adds a lossless producer's element to the queue when there's room.  The queue holds fewer
     * elements for a lossless producer: LOSSLESS_QUEUE_LIMIT, or a share of a weighted queue's maximum weight.
     * @return true if queued
     */
    private boolean enqueueLossless(E e)
    {
        if(mWeigher != null)
        {
            long weight = mWeigher.applyAsLong(e);
            long queuedWeight = mQueuedWeight.addAndGet(weight);
            long maximum = Math.max(1, mMaximumQueuedWeight / LOSSLESS_WEIGHT_DIVISOR);

            if(queuedWeight > maximum && queuedWeight > weight)
            {
                mQueuedWeight.addAndGet(-weight);
                return false;
            }
        }
        else if(mQueueSize.get() >= Math.min(mMaxQueueSize, LOSSLESS_QUEUE_LIMIT))
        {
            return false;
        }

        mQueue.add(e);
        mQueueSize.incrementAndGet();
        return true;
    }

    /**
     * Starts this buffer processor and allows queuing of incoming buffers.
     */
    public void start()
    {
        if(mRunning.compareAndSet(false, true))
        {
            if(mScheduledFuture != null)
            {
                //Note: this has to be false because downstream implementations may have acquired locks and they must
                //be able to release those locks or we'll get a deadlock situation.
                mScheduledFuture.cancel(false);
            }

            if(mExecutorService != null)
            {
                mExecutorService.shutdown();
                mExecutorService = null;
            }

            mQueue.clear();
            mQueueSize.set(0);
            mQueuedWeight.set(0);
            mLossless = false;
            mExecutorService = Executors.newSingleThreadScheduledExecutor(new NamingThreadFactory(mThreadName));

            Runnable r = (mHeartbeatManager != null ? new ProcessorWithHeartbeat() : new Processor());
            mScheduledFuture = mExecutorService.scheduleAtFixedRate(r, 0, mInterval, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Stops this buffer processor and waits up to two seconds for the processing thread to terminate.
     */
    public void stop()
    {
        if(mRunning.compareAndSet(true, false))
        {
            if(mScheduledFuture != null)
            {
                //Note: this has to be false because downstream implementations may have acquired locks and they must
                //be able to release those locks or we'll get a deadlock situation.
                mScheduledFuture.cancel(false);
                mScheduledFuture = null;
                mQueue.clear();
                mQueueSize.set(0);
                mQueuedWeight.set(0);
            }

            if(mExecutorService != null)
            {
                mExecutorService.shutdown();
                mExecutorService = null;
            }
        }
    }

    /**
     * Stops this buffer processor and flushes the queue to the listener
     */
    public void flushAndStop()
    {
        if(mRunning.compareAndSet(true, false))
        {
            if(mScheduledFuture != null)
            {
                //Note: this has to be false because downstream implementations may have acquired locks and they must
                //be able to release those locks or we'll get a deadlock situation.
                mScheduledFuture.cancel(false);
                mScheduledFuture = null;
            }

            if(mExecutorService != null)
            {
                mExecutorService.shutdown();
                mExecutorService = null;
            }

            List<E> elements = new ArrayList<>(Math.min(mMaxQueueSize, 1024));

            int drained = mQueue.drainTo(elements, mMaxQueueSize);

            if(drained > 0)
            {
                mQueueSize.addAndGet(-drained);
            }

            for(E element: elements)
            {
                if(mListener != null)
                {
                    try
                    {
                        mListener.receive(element);
                    }
                    catch(Throwable t)
                    {
                        mLog.error("Error while flusing and dispatching element [" + element.getClass() + "] to listener [" +
                                mListener.getClass() + "]", t);
                    }
                }

                release(element);
            }

            //Anything beyond the bound is discarded rather than flushed - this is a shutdown path.
            mQueue.clear();
            mQueueSize.set(0);
            mQueuedWeight.set(0);
        }
    }

    /**
     * Indicates if this processor is currently running
     */
    public boolean isRunning()
    {
        return mRunning.get();
    }

    /**
     * Processes elements from the queue.  Note: this should only be invoked on the Processor thread.
     */
    private void process()
    {
        //Upstream #3038: pass a lossless producer's backpressure on to the dispatchers downstream
        if(mLossless && !LOSSLESS.get())
        {
            LOSSLESS.set(Boolean.TRUE);
        }

        mDrainList.clear();

        int drained = mQueue.drainTo(mDrainList, mMaxQueueSize);

        if(drained > 0)
        {
            mQueueSize.addAndGet(-drained);
        }

        for(int x = 0; x < mDrainList.size(); x++)
        {
            E element = mDrainList.get(x);

            if(mRunning.get() && mListener != null)
            {
                try
                {
                    mListener.receive(element);
                }
                catch(Throwable t)
                {
                    mLog.error("Error while dispatching element [" + element.getClass() + "] to listener [" +
                            mListener.getClass() + "]", t);
                }
            }

            release(element);
        }

        //Release references to the dispatched batch so it can be collected before the next interval.
        mDrainList.clear();

        reportOverflow();
    }

    /**
     * Reports queue overflow, rate limited so that a sustained overflow does not flood the log.  Invoked from the
     * processor thread only.
     */
    private void reportOverflow()
    {
        long drops = mDropCount.get();

        if(drops > mDropCountAtLastLog)
        {
            long now = System.currentTimeMillis();

            if(!mDropEpisodeActive || (now - mLastDropLogTimestamp) >= DROP_LOG_INTERVAL_MS)
            {
                if(mWeigher != null)
                {
                    mLog.warn("Dispatcher [{}] queue overflow - refused [{}] newest elements ([{}] total) - consumer " +
                            "is not keeping pace with producer - queue bound is [{}] samples", mThreadName,
                            (drops - mDropCountAtLastLog), drops, mMaximumQueuedWeight);
                }
                else
                {
                    mLog.warn("Dispatcher [{}] queue overflow - discarded [{}] oldest elements ([{}] total) - consumer is " +
                            "not keeping pace with producer - queue bound is [{}] elements", mThreadName,
                            (drops - mDropCountAtLastLog), drops, mMaxQueueSize);
                }
                mLastDropLogTimestamp = now;
                mDropCountAtLastLog = drops;
                mDropEpisodeActive = true;
            }
        }
        else if(mDropEpisodeActive && (mWeigher != null ?
                mQueuedWeight.get() < (mMaximumQueuedWeight * RECOVERY_THRESHOLD) :
                mQueueSize.get() < (mMaxQueueSize * RECOVERY_THRESHOLD)))
        {
            mLog.info("Dispatcher [{}] queue recovered - [{}] elements discarded in total", mThreadName, drops);
            mDropEpisodeActive = false;
        }
    }

    /**
     * Processor to service the buffer queue and distribute the buffers to the registered listener
     */
    class Processor implements Runnable
    {
        private final AtomicBoolean mRunning = new AtomicBoolean();

        @Override
        public void run()
        {
            if(mRunning.compareAndSet(false, true))
            {
                process();
                mRunning.set(false);
            }
        }
    }

    /**
     * Processor to service the buffer queue and distribute the buffers to the registered listener.  Includes a
     * support for commanding a heart beat with each processing interval.
     */
    class ProcessorWithHeartbeat implements Runnable
    {
        private final AtomicBoolean mRunning = new AtomicBoolean();

        @Override
        public void run()
        {
            if(mRunning.compareAndSet(false, true))
            {
                process();

                try
                {
                    mHeartbeatManager.broadcast();
                }
                catch(Throwable t)
                {
                    mLog.error("Error broadcasting heartbeat during Dispatcher processing interval", t);
                }

                mRunning.set(false);
            }
        }
    }
}
