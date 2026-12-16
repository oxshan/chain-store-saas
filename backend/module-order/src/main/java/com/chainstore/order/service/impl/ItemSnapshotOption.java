package com.chainstore.order.service.impl;

import lombok.NonNull;

record ItemSnapshotOption(@NonNull Long optionId, @NonNull String name, @NonNull String type, @NonNull String value) {
}
