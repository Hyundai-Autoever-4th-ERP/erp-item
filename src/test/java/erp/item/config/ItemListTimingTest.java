package erp.item.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class ItemListTimingTest {
    @Test
    void recordsOnlyTheCurrentRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setQueryString("q=private");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            long start = System.nanoTime();
            ItemListTiming.recordLookup(start);
            assertThat(ItemListTiming.phases(request, start, System.nanoTime()))
                    .matches(" beforeLookupUs=0 repositoryUs=[0-9]+ afterLookupUs=[0-9]+");
            assertThat(ItemListTiming.phases(new MockHttpServletRequest(), start, System.nanoTime())).isEmpty();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }
}
