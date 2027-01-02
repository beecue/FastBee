package com.fastbee.sip.service;

import com.baomidou.dynamic.datasource.tx.TransactionContext;
import com.fastbee.sip.domain.SipDevice;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.function.Supplier;

/** 扫描顺序只用于本次诊断。逐台调用事务代理，禁止加入整批事务。 */
@Slf4j
public final class SipOfflineBatch {
    public enum Reason {
        SCAN, DEVICE, PRODUCT, REGISTRATION, CHANNEL, WRITE_COUNT
    }

    public enum Skip {
        DELETED, REFRESHED, INACTIVE, CURRENT, CHANNEL_REFRESHED, OFFLINE
    }

    public record Outcome(boolean device, int channels, Skip skip) {
        public static Outcome skipped(Skip reason) {
            return new Outcome(false, 0, reason);
        }
    }

    private static final class Rejection extends RuntimeException {
        private final Reason reason;
        private Rejection(Reason reason) {
            super(reason.name(), null, false, false);
            this.reason = reason;
        }
    }

    /** 只有本次显式校验拒绝且独立事务已结束，才允许跳到下一台。 */
    public static final class Attempt {
        private int completion = TransactionSynchronization.STATUS_UNKNOWN;
        private boolean started;

        private Attempt() {}

        public static Attempt beginUnregister() {
            Attempt attempt = new Attempt();
            attempt.begin();
            return attempt;
        }

        public void begin() {
            if (started || TransactionContext.getXID() == null) {
                throw new IllegalStateException("SIP 缺少独立事务");
            }
            started = true;
            TransactionContext.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    completion = status;
                }
            });
            checkInterrupt();
        }

        public void expect(boolean valid, Reason reason) {
            if (!valid) {
                throw new Rejection(reason);
            }
        }

        public void checkInterrupt() {
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("SIP 离线检查中断");
            }
        }
    }

    private int total = -1;
    private int visited;
    private int changed;
    private int devices;
    private long channels;
    private int skipped;
    private String firstSkip = "-";
    private String firstChange = "-";
    private int rejected;
    private String first = "-";

    private SipOfflineBatch() {}

    public static void check(Integer timeout, ISipDeviceChannelService service, Supplier<List<SipDevice>> scan) {
        new SipOfflineBatch().run(timeout, service, scan);
    }

    private static boolean independent() {
        return TransactionContext.getXID() == null && TransactionContext.getSynchronizations().isEmpty()
                && !TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isSynchronizationActive();
    }

    private void run(Integer timeout, ISipDeviceChannelService service, Supplier<List<SipDevice>> scan) {
        if (timeout == null || timeout <= 0 || service == null || scan == null || !independent()) {
            throw failure("GLOBAL");
        }
        if (Thread.currentThread().isInterrupted()) {
            throw failure("INTERRUPTED");
        }
        List<SipDevice> rows;
        try {
            rows = scan.get();
            total = rows.size();
        } catch (Exception ex) {
            throw failure(interrupted(ex) ? "INTERRUPTED" : "SCAN");
        }
        if (!independent()) {
            throw failure("CONTEXT");
        }
        if (Thread.currentThread().isInterrupted()) {
            throw failure("INTERRUPTED");
        }
        for (SipDevice row : rows) {
            if (!independent() || Thread.currentThread().isInterrupted()) {
                throw failure(Thread.currentThread().isInterrupted() ? "INTERRUPTED" : "CONTEXT");
            }
            Attempt attempt = new Attempt();
            visited++;
            Outcome outcome;
            try {
                outcome = service.markExpiredChannels(row, timeout, attempt);
            } catch (Exception ex) {
                boolean cancelled = interrupted(ex);
                if (ex instanceof Rejection refusal && independent()
                        && attempt.completion == TransactionSynchronization.STATUS_ROLLED_BACK) {
                    rejected++;
                    remember(refusal.reason.name());
                    if (cancelled) {
                        throw failure("INTERRUPTED");
                    }
                    continue;
                }
                throw failure(cancelled ? "INTERRUPTED"
                        : attempt.completion == TransactionSynchronization.STATUS_ROLLED_BACK
                            ? "FAULT_ROLLED_BACK" : "UNKNOWN");
            }
            if (outcome == null || !independent()
                    || attempt.completion != TransactionSynchronization.STATUS_COMMITTED) {
                throw failure("UNKNOWN");
            }
            if (outcome.skip() != null) {
                if (skipped++ == 0) {
                    firstSkip = visited + "/" + outcome.skip().name();
                }
            } else {
                if (changed++ == 0) {
                    firstChange = String.valueOf(visited);
                }
                devices += outcome.device() ? 1 : 0;
                channels += outcome.channels();
            }
            if (Thread.currentThread().isInterrupted()) {
                throw failure("INTERRUPTED");
            }
        }
        if (rejected > 0) {
            throw failure("PARTIAL");
        }
        log.info("{}", summary("OK"));
    }

    private static boolean interrupted(Throwable error) {
        for (int i = 0; error != null && i < 16; i++, error = error.getCause()) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return Thread.currentThread().isInterrupted();
    }

    private void remember(String reason) {
        if ("-".equals(first)) {
            first = visited + "/" + reason;
        }
    }

    private String summary(String result) {
        String left = total < 0 ? "?" : visited == total ? "-" : (visited + 1) + ".." + total;
        return "SIP result=" + result + " total=" + total + " visited=" + visited
                + " changed=" + changed + " devices=" + devices + " channels=" + channels
                + " skipped=" + skipped + " rejected=" + rejected
                + " first=" + first + " firstChange=" + firstChange + " firstSkip=" + firstSkip + " left=" + left;
    }

    private RuntimeException failure(String result) {
        remember(result);
        String message = summary(result);
        // 反射入口可能截短堆栈。只报序号、枚举与计数，不拼接原异常、设备号或 SQL。
        log.warn("{}", message);
        return new IllegalStateException(message);
    }
}
