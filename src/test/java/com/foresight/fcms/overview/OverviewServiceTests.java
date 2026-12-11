package com.foresight.fcms.overview;

import com.foresight.fcms.accounting.service.AccountingShortcuts;
import com.foresight.fcms.accounting.service.FinancialPeriodService;
import com.foresight.fcms.auth.service.AccessService;
import com.foresight.fcms.workforce.service.WorkforceShortcuts;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OverviewServiceTests {
    @Test void missingPeriodDoesNotLoadQueuesOrImplyTheyAreEmpty() {
        var access = mock(AccessService.class);
        var workforce = mock(WorkforceShortcuts.class);
        var accounting = mock(AccountingShortcuts.class);
        var periods = mock(FinancialPeriodService.class);
        when(periods.openOn(any())).thenReturn(Optional.empty());
        var view = new OverviewService(access, periods, workforce, accounting).read("", "");
        assertNull(view.period());
        assertNull(view.mine());
        assertNull(view.reviews());
        verify(access).require("dashboard.read");
        verifyNoInteractions(workforce, accounting);
    }
}
