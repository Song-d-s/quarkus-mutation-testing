package io.quarkiverse.mutationtesting.test.discovery;

import org.hibernate.validator.constraints.Length;

public class Stock {

    @Sku
    public String unit;

    public void add(@Sku String unit, @ShortSku String shelf, @Length(max = 9) String note) {
    }
}
