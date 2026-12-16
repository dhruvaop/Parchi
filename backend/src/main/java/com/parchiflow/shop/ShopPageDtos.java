package com.parchiflow.shop;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ShopPageDtos {
    private ShopPageDtos() {}

    public record Section(
            @NotBlank @Size(max = 32) String key,
            @NotNull Boolean enabled,
            @NotNull @Size(max = 24) List<@NotNull Long> itemIds) {}

    public record Layout(@NotNull @Size(max = 2) List<@Valid @NotNull Section> sections) {}

    public record PublicBlock(String key, boolean enabled, List<Long> itemIds) {}
}
