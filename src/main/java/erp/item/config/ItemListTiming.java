package erp.item.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.concurrent.TimeUnit;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public record ItemListTiming(long started, long finished) {
    public static void recordLookup(long started) {
        long finished = System.nanoTime();
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            attributes.getRequest().setAttribute(ItemListTiming.class.getName(), new ItemListTiming(started, finished));
        }
    }

    static String phases(HttpServletRequest request, long start, long end) {
        if (!(request.getAttribute(ItemListTiming.class.getName()) instanceof ItemListTiming timing)) {
            return "";
        }
        // 조회에는 트랜잭션과 행 변환이, 조회 이후에는 응답 작성과 필터 종료가 포함된다.
        return " beforeLookupUs=" + TimeUnit.NANOSECONDS.toMicros(timing.started - start)
                + " repositoryUs=" + TimeUnit.NANOSECONDS.toMicros(timing.finished - timing.started)
                + " afterLookupUs=" + TimeUnit.NANOSECONDS.toMicros(end - timing.finished);
    }
}
