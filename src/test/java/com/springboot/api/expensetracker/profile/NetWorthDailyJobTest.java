package com.springboot.api.expensetracker.profile;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NetWorthDailyJobTest {

    @Test
    void oneFailedPointDoesntStopEveryoneElses() {
        NetWorthSnapshotRepository snapshots = mock(NetWorthSnapshotRepository.class);
        AssetRepository assets = mock(AssetRepository.class);
        when(assets.findUserIdsWithAssets()).thenReturn(List.of(1L, 2L));
        when(assets.findByUserIdOrderByCreatedAtAscIdAsc(any())).thenReturn(List.of());
        when(snapshots.save(any())).thenThrow(new IllegalStateException("bad row")).thenAnswer(i -> i.getArgument(0));

        AssetService service = mock(AssetService.class);
        doThrow(new IllegalStateException("Plaid is down")).when(service).refreshLinked(2L, false);

        new NetWorthNightlyJob(assets, service, new NetWorthHistoryService(snapshots, "America/Chicago")).recordEveryone();

        verify(service).refreshLinked(1L, false);
        verify(snapshots, times(2)).save(any());
    }
}
