package com.cargosetu.movedocs;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;


/** A photo of the vehicle (stored in the private TRIP_DOCUMENTS bucket). */
@Entity
@Table(name = "tbl_vehicle_condition_photo")
@Getter
@Setter
@NoArgsConstructor
public class VehicleConditionPhoto {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "photo_id")
    private Long id;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "photo_key", length = 500)
    private String photoKey;
    @Column(name = "caption", length = 150)
    private String caption;
}
