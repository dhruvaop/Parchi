package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.parchiflow.audit.AuditService;
import com.parchiflow.parchi.ParchiService;
import com.parchiflow.security.AuthUser;
import com.parchiflow.web.ApiException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;

/** Delete hides one parchi row and writes an audit line. It never writes the udhaar ledger. */
@ExtendWith(MockitoExtension.class)
class ParchiDeleteUnitTest {

    @Mock JdbcTemplate jdbc;
    @Mock AuditService audit;
    ParchiService service;

    @BeforeEach
    void setUp() {
        service = new ParchiService(jdbc, audit);
    }

    @Test
    void deleteSetsDeletedAtAndAuditsWithoutWritingUdhaar() {
        when(jdbc.queryForList(anyString(), eq(String.class), anyLong(), anyLong())).thenReturn(List.of("ESTIMATED"));
        when(jdbc.update(anyString(), anyLong(), anyLong())).thenReturn(1);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), anyLong())).thenReturn(2);
        service.delete(new AuthUser(8L, 3L, "SHOPKEEPER"), 42L, "203.0.113.9");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq(42L), eq(3L));
        assertThat(sql.getValue()).contains("SET deleted_at").contains("shop_id = ?").contains("deleted_at IS NULL")
                .doesNotContain("udhaar_records");
        verify(jdbc).queryForObject(anyString(), eq(Integer.class), eq(42L));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, ?>> meta = ArgumentCaptor.forClass(Map.class);
        verify(audit).log(eq(AuditService.PARCHI_DELETED), eq(8L), eq(3L), eq("203.0.113.9"), meta.capture());
        assertThat(meta.getValue().get("parchiId")).isEqualTo(42L);
        assertThat(meta.getValue().get("udhaarKept")).isEqualTo(true);
        assertThat(meta.getValue().toString()).doesNotContain("phone").doesNotContain("token");
    }

    @Test
    void missingOrForeignOrAlreadyDeletedIs404AndWritesNothing() {
        when(jdbc.queryForList(anyString(), eq(String.class), anyLong(), anyLong())).thenReturn(List.of());
        assertThatThrownBy(() -> service.delete(new AuthUser(1L, 2L, "SHOPKEEPER"), 99L, "127.0.0.1"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).status())
                .isEqualTo(HttpStatus.NOT_FOUND);
        verifyNoInteractions(audit);
        verify(jdbc, never()).update(anyString(), anyLong(), anyLong());
    }
}
