package app.macchiatto;

import java.util.*;
import java.util.concurrent.atomic.LongAdder;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Single append point. Snapshot consumers retain references, never the ring lock.
 */
final class History {
    static final int CAPACITY = 100_000;
    static final long BUDGET = 64L << 20;
    static final int PAGE = 200;

    record Message(long id, long time, String topic, String source, byte[] body, int qos,
                   boolean sent, boolean retain, boolean duplicate, String sender) {
        Message withSender(String label) {
            return new Message(id,time,topic,source,body,qos,sent,retain,duplicate,label);
        }
        long cost() {
            return 112L + 2L * (topic.length() + source.length()) + body.length;
        }
    }

    record Query(String filter, int direction, String search, int scope) {
        Query(String filter, int direction, String search) { this(filter, direction, search, 0); }
        boolean accepts(Message m) {
            if (direction == 1 && m.sent || direction == 2 && !m.sent) return false;
            if (!filter.isEmpty() && !(m.sent ? Payload.matches(filter, m.topic) : m.source.equals(filter)))
                return false;
            return search.isEmpty() || (scope != 2 && m.topic.toLowerCase(Locale.ROOT).contains(search))
                    || (scope != 1 && new String(m.body, UTF_8).toLowerCase(Locale.ROOT).contains(search));
        }
    }

    record Page(List<Message> rows, long first, long end, boolean older) {
    }

    // A single pending wake-up is enough. Never enqueue message bodies on the UI dispatcher.
    private final Runnable onChange;
    private boolean pending;

    History() { this(null); }
    History(Runnable onChange) { this(onChange, false); }
    History(Runnable onChange, boolean persistent) {
        this.onChange = onChange;
        // Reserve IDs for older rows. A live arrival never needs to be renumbered during async restore.
        if (persistent) head = tail = CAPACITY;
    }

    private boolean cleared;

    synchronized void restore(List<Message> newestFirst) {
        if (cleared || head != CAPACITY) return;
        for (var m : newestFirst) {
            if (tail - head >= CAPACITY || size + m.cost() > BUDGET) break;
            ring[(int)--head] = m;
            size += m.cost();
        }
        if (head < CAPACITY) {
            revision++;
            signal();
        }
    }

    record Delta(long first, long end, long revision, Message[] rows) {}

    synchronized Delta changes(long cursor) {
        return new Delta(head, tail, revision, chunk(cursor, tail));
    }

    synchronized Message at(long id) {
        return id >= head && id < tail ? ring[(int)(id % CAPACITY)] : null;
    }

    private void signal() {
        if (onChange != null && !pending) {
            pending = true;
            onChange.run();
        }
    }

    synchronized void arm() { pending = false; }

    private final Message[] ring = new Message[CAPACITY];
    private long size, head;
    private volatile long tail;
    private volatile long revision;
    final LongAdder count = new LongAdder();
    final LongAdder traffic = new LongAdder();

    synchronized Message add(long time, String topic, String source, byte[] body, int qos, boolean sent,
                             boolean retain, boolean duplicate, String sender) {
        Message m = new Message(tail, time, topic, source, body, qos, sent, retain, duplicate, sender);
        while (head < tail && (tail - head >= CAPACITY || size + m.cost() > BUDGET)) {
            int index = (int) (head++ % CAPACITY);
            size -= ring[index].cost();
            ring[index] = null;
        }
        ring[(int) (tail % CAPACITY)] = m;
        size += m.cost();
        count.increment();
        traffic.add(body.length);
        tail++;
        signal();
        return m;
    }

    synchronized void clear() {
        cleared = true;
        Arrays.fill(ring, null);
        head = tail;
        size = 0;
        revision++;
        signal();
    }

    long revision() { return revision; }

    synchronized void delivery(Message pending, String label) {
        int slot = (int)(pending.id % CAPACITY);
        if (ring[slot] == pending) {
            ring[slot] = pending.withSender(label);
            revision++;
            signal();
        }
    }

    Message previous(Message m) {
        long cursor = m.id;
        while (cursor > start()) {
            long begin = Math.max(0, cursor - 256);
            var batch = chunk(begin,cursor);
            for (int i=batch.length-1;i>=0;i--)
                if (batch[i].topic.equals(m.topic) && batch[i].sent == m.sent) return batch[i];
            cursor = begin;
        }
        return null;
    }

    long end() {
        return tail;
    }
    synchronized long bytesUsed() { return size; }

    synchronized long start() {
        return head;
    }

    private synchronized Message[] chunk(long begin, long end) {
        begin = Math.max(head, begin);
        end = Math.min(end, tail);
        if (begin >= end) return new Message[0];
        Message[] batch = new Message[(int) (end - begin)];
        int index = (int) (begin % CAPACITY);
        int n = Math.min(CAPACITY - index, batch.length);
        System.arraycopy(ring, index, batch, 0, n);
        if (n < batch.length) System.arraycopy(ring, 0, batch, n, batch.length - n);
        return batch;
    }

    // Unfiltered live view needs just two bounded array copies, even when the ring wraps.
    synchronized Page latest(long before) {
        long end = Math.min(tail, before);
        long begin = Math.max(head, end - PAGE);
        return new Page(Arrays.asList(chunk(begin, end)), begin, end, begin > head);
    }

    // Owned by the single history reader. Reuse matches for the unchanged prefix.
    private Query cachedQuery;
    private Page cachedPage;
    private long cachedRevision;

    Page page(Query q, long before) {
        long end = Math.min(tail, before), cursor = end;
        long version = revision;
        Page prior = q.equals(cachedQuery) && version == cachedRevision && cachedPage.end <= end
                && cachedPage.end > start() ? cachedPage : null;
        long floor = prior == null ? 0 : prior.end;
        List<Message> rows = new ArrayList<>();
        boolean older = false;
        outer:
        while (cursor > Math.max(floor,start()) && !Thread.currentThread().isInterrupted()) {
            long begin = Math.max(floor, cursor - 256);
            Message[] batch = chunk(begin, cursor);
            for (int i = batch.length - 1; i >= 0; i--) {
                if (!q.accepts(batch[i])) continue;
                if (rows.size() == PAGE) {
                    older = true;
                    break outer;
                }
                rows.add(batch[i]);
            }
            cursor = begin;
        }
        if (prior != null && !older) {
            long oldest = start();
            for (int i=prior.rows.size()-1;i>=0;i--) {
                Message m = prior.rows.get(i);
                if (m.id < oldest) break;
                if (rows.size() == PAGE) { older = true; break; }
                rows.add(m);
            }
            older |= prior.older && prior.first > oldest;
        }
        Collections.reverse(rows);
        cachedQuery = q;
        cachedRevision = version;
        return cachedPage = new Page(rows, rows.isEmpty() ? end : rows.getFirst().id, end, older);
    }

    List<Message> snapshot() {
        long end = tail;
        return Arrays.asList(chunk(start(), end));
    }
}
