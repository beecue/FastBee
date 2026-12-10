package com.fastbee.common.core.domain;

import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;

@Data
public class PageParam implements Serializable {

    private static final Integer PAGE_NO = 1;
    private static final Integer PAGE_SIZE = 10;

    @NotNull(message = "{validation.page.number.required}")
    @Min(value = 1, message = "{validation.page.number.min}")
    private Integer pageNo = PAGE_NO;

    @NotNull(message = "{validation.page.size.required}")
    @Min(value = 1, message = "{validation.page.size.min}")
    @Max(value = 100, message = "{validation.page.size.max}")
    private Integer pageSize = PAGE_SIZE;

}
