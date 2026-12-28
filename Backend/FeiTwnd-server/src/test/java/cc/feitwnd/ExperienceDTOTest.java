package cc.feitwnd;

import cc.feitwnd.dto.ExperienceDTO;
import cc.feitwnd.json.JacksonObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class ExperienceDTOTest {
    private final JacksonObjectMapper mapper = new JacksonObjectMapper();

    @Test
    void acceptsMonthAndFullDate() throws Exception {
        var dto = mapper.readValue("""
                {"startDate":"2022-07","endDate":"2024-02-29"}
                """, ExperienceDTO.class);
        assertEquals(LocalDate.of(2022, 7, 1), dto.getStartDate());
        assertEquals(LocalDate.of(2024, 2, 29), dto.getEndDate());
    }

    @Test
    void emptyEndDateMeansOngoingAndInvalidDatesFail() throws Exception {
        assertNull(mapper.readValue("{\"endDate\":\"\"}", ExperienceDTO.class).getEndDate());
        assertThrows(InvalidFormatException.class, () ->
                mapper.readValue("{\"startDate\":\"2023-02-29\"}", ExperienceDTO.class));
    }
}
