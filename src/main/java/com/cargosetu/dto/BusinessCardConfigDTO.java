package com.cargosetu.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A business card's look (accentColor, visibleFields) plus the display fields it shows. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BusinessCardConfigDTO {
    private String accentColor;
    /** Field codes this card currently shows, e.g. ["EMAIL", "PHONE", "CITY", "WEBSITE"]. */
    private java.util.List<String> visibleFields;
    /** Layout code, e.g. "DIAGONAL", "BORDERED", "BLOCK". */
    private String template;

    // Display fields the client renders the card from — same shape for COMPANY and STAFF owners,
    // unused ones left null.
    private String name;
    private String subtitle;
    private String logoUrl;
    private String email;
    private String phone;
    private String city;
    private String state;
    private String website;
}
