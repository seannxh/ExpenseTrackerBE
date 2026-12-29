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

        new NetWorthHistoryService(snapshots, assets, "America/Chicago").recordEveryone();

        verify(snapshots, times(2)).save(any());
    }
}
