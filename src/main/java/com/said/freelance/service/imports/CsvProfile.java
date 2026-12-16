package com.said.freelance.service.imports;

/** Header aliases for one platform export. */
record CsvProfile(
    String[] date,
    String[] amount,
    String[] fee,
    String[] net,
    String[] type,
    String[] description,
    String[] client,
    String[] contract,
    String[] currency,
    String[] externalId,
    String[] status) {

    static String[] aliases(String... values) {
        return values;
    }
}
