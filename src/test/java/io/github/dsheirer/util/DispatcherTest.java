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
package io.github.dsheirer.util;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies dispatcher queue limits.
 */
public class DispatcherTest
{
    private static final int MAXIMUM_QUEUE_SIZE = 4;

    /**
     * Sends the count of elements while the dispatcher's listener is blocked on the first element.
     * @return elements received by the listener after it is unblocked
     */
    private static List<Integer> dispatchWhileBlocked(Dispatcher<Integer> dispatcher, int count) throws Exception
    {
        List<Integer> received = new CopyOnWriteArrayList<>();
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        dispatcher.setListener(element -> {
            received.add(element);
            blocked.countDown();

            try
            {
                release.await();
            }
            catch(InterruptedException ie)
            {
                Thread.currentThread().interrupt();
            }
        });

        dispatcher.start();
        dispatcher.receive(0);
        assertTrue(blocked.await(5, TimeUnit.SECONDS), "Listener did not receive the first element");

        for(int x = 1; x <= count; x++)
        {
            dispatcher.receive(x);
        }

        release.countDown();
        return received;
    }

    private static void awaitSize(List<Integer> list, int size) throws Exception
    {
        long timeout = System.currentTimeMillis() + 5000;

        while(list.size() < size && System.currentTimeMillis() < timeout)
        {
            Thread.sleep(5);
        }
    }

    /**
     * Test: AP-fork - receive() on a full bounded queue discards the oldest queued elements (ap-15.8), so a consumer
     * that falls behind resumes with the latest data, and the queued elements stay in order.
     */
    @Test
    void boundedQueueDropsOldestElementsWhenFull() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, MAXIMUM_QUEUE_SIZE);
        List<Integer> received = dispatchWhileBlocked(dispatcher, MAXIMUM_QUEUE_SIZE + 10);
        awaitSize(received, MAXIMUM_QUEUE_SIZE + 1);
        Thread.sleep(50);
        dispatcher.stop();

        assertEquals(List.of(0, 11, 12, 13, 14), received);
    }

    /**
     * Test: offer() on a full bounded queue refuses the new element and keeps the queued elements (upstream #2534 -
     * the polyphase channelizer drops whole batches this way).
     */
    @Test
    void offerRefusesNewestElementsWhenFull() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, MAXIMUM_QUEUE_SIZE);
        List<Integer> received = new CopyOnWriteArrayList<>();
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        dispatcher.setListener(element -> {
            received.add(element);
            blocked.countDown();

            try
            {
                release.await();
            }
            catch(InterruptedException ie)
            {
                Thread.currentThread().interrupt();
            }
        });

        dispatcher.start();
        assertTrue(dispatcher.offer(0));
        assertTrue(blocked.await(5, TimeUnit.SECONDS), "Listener did not receive the first element");

        int accepted = 0;

        for(int x = 1; x <= MAXIMUM_QUEUE_SIZE + 10; x++)
        {
            if(dispatcher.offer(x))
            {
                accepted++;
            }
        }

        assertEquals(MAXIMUM_QUEUE_SIZE, accepted, "Offers beyond the bound are refused");
        release.countDown();
        awaitSize(received, MAXIMUM_QUEUE_SIZE + 1);
        Thread.sleep(50);
        dispatcher.stop();

        assertEquals(List.of(0, 1, 2, 3, 4), received);
        assertTrue(!dispatcher.offer(99), "A stopped dispatcher refuses offers");
    }

    /**
     * Test: a bounded dispatcher resumes delivery after an overflow.
     */
    @Test
    void boundedQueueRecoversAfterOverflow() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, MAXIMUM_QUEUE_SIZE);
        List<Integer> received = dispatchWhileBlocked(dispatcher, MAXIMUM_QUEUE_SIZE + 10);
        awaitSize(received, MAXIMUM_QUEUE_SIZE + 1);
        dispatcher.receive(99);
        awaitSize(received, MAXIMUM_QUEUE_SIZE + 2);
        dispatcher.stop();

        assertEquals(99, received.get(received.size() - 1));
    }

    /**
     * Test: an unbounded dispatcher doesn't drop elements.
     */
    @Test
    void unboundedQueueKeepsAllElements() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1);
        List<Integer> received = dispatchWhileBlocked(dispatcher, 100);
        awaitSize(received, 101);
        dispatcher.stop();

        assertEquals(101, received.size());
    }

    /**
     * Test: a weight-bounded queue drops elements that would exceed the maximum weight and keeps lighter ones.
     */
    @Test
    void weightBoundedQueueDropsElementsOverMaximumWeight() throws Exception
    {
        //Each element weighs its own value: 1 + 2 + 3 = 6 is queued, then 4 would exceed 6 and is dropped, then 0 fits
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, Integer::longValue, 6);
        List<Integer> received = dispatchWhileBlocked(dispatcher, 4);
        dispatcher.receive(0);
        awaitSize(received, 5);
        Thread.sleep(50);
        dispatcher.stop();

        assertEquals(List.of(0, 1, 2, 3, 0), received);
    }

    /**
     * Test: an element heavier than the maximum weight is delivered when nothing else is queued.
     */
    @Test
    void weightBoundedQueueAcceptsHeavyElementWhenEmpty() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, Integer::longValue, 6);
        List<Integer> received = dispatchWhileBlocked(dispatcher, 0);
        dispatcher.receive(100);
        dispatcher.receive(1);
        awaitSize(received, 2);
        Thread.sleep(50);
        dispatcher.stop();

        assertEquals(List.of(0, 100), received);
    }

    /**
     * Test: processed elements release their weight so that the queue accepts new elements after an overflow.
     */
    @Test
    void weightBoundedQueueRecoversAfterOverflow() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, Integer::longValue, 6);
        List<Integer> received = dispatchWhileBlocked(dispatcher, 10);
        awaitSize(received, 4);
        Thread.sleep(50);

        for(int x = 0; x < 3; x++)
        {
            //The listener sees each element before the dispatcher releases its weight, so retry until it's accepted
            long timeout = System.currentTimeMillis() + 5000;

            while(!dispatcher.offer(5) && System.currentTimeMillis() < timeout)
            {
                Thread.sleep(5);
            }

            awaitSize(received, 5 + x);
        }

        dispatcher.stop();

        assertEquals(List.of(0, 1, 2, 3, 5, 5, 5), received);
    }

    /**
     * Test: AP-fork (1.0.0-ap-9) - the polyphase channelizer starts its weight-bounded queue with a generous
     * provisional bound and replaces it with the real bound once the tuner reports a sample rate.  Lowering the bound
     * while running takes effect for the next element and a later raise lets heavier backlogs through again.
     */
    @Test
    void weightBoundCanBeChangedWhileRunning() throws Exception
    {
        Dispatcher<Integer> dispatcher = new Dispatcher<>("test", 1, Integer::longValue, 1_000);
        assertEquals(1_000, dispatcher.getMaximumQueuedWeight());
        dispatcher.setMaximumQueuedWeight(6);
        List<Integer> received = dispatchWhileBlocked(dispatcher, 4);
        awaitSize(received, 4);
        Thread.sleep(50);
        assertEquals(List.of(0, 1, 2, 3), received);

        dispatcher.setMaximumQueuedWeight(100);
        dispatcher.receive(50);
        dispatcher.receive(40);
        awaitSize(received, 6);
        Thread.sleep(50);
        dispatcher.stop();

        assertEquals(List.of(0, 1, 2, 3, 50, 40), received);
        assertEquals(0, dispatcher.getQueuedWeight());
    }
}
