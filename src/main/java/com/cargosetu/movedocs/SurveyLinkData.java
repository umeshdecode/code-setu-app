package com.cargosetu.movedocs;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Survey link views: what staff see, and what the customer's form reads and sends. */
public final class SurveyLinkData {
    private SurveyLinkData() {
    }

    /** A link as staff see it. */
    @Data
    public static class Link {
        private String token;
        private String url;
        private String state;
        private LocalDateTime expiresAt;
        private LocalDateTime submittedAt;
        private Integer itemCount;
        private String customerNote;
        private LocalDateTime createdAt;
    }

    /** Staff request to make a link. */
    @Data
    public static class CreateRequest {
        /** Days the link stays open, 1 to 30 (default 7). */
        private Integer validDays;
    }

    /** What the customer's form shows. Nothing private beyond the customer's own move. */
    @Data
    public static class Form {
        private String state;
        private String companyName;
        private String companyPhone;
        private String customerName;
        private String fromCity;
        private String toCity;
        private LocalDateTime expiresAt;
        private List<Choice> rooms = new ArrayList<>();
        private List<Choice> items = new ArrayList<>();
    }

    @Data
    public static class Choice {
        private String code;
        private String label;
    }

    /** What the customer sends. */
    @Data
    public static class Submission {
        private List<Item> items = new ArrayList<>();
        private String note;
    }

    @Data
    public static class Item {
        /** SURVEY_ROOM code or a room name typed by the customer. */
        private String room;
        /** ITEM_VOLUME code, or null with a typed name. */
        private String itemType;
        private String itemName;
        private Integer quantity;
        /** Value of one piece, optional. */
        private BigDecimal declaredValue;
        private String remarks;
    }
}
