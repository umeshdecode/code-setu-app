package com.cargosetu.controller;

import com.cargosetu.dto.ClientServiceDTO;
import com.cargosetu.service.ClientServices;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(BaseURL.BASE_URL+BaseURL.SYSTEM_CONFIG)
public class ClientServiceController {

    public ClientServiceController(ClientServices clientServices) {
        this.clientServices = clientServices;
    }

    private final ClientServices clientServices;

    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SYSTEMCONFIG_READ)")
    @GetMapping("")
    public GenericDataDTO getClientService() {
        return clientServices.getClientServiceList();
    }
    

    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SYSTEMCONFIG_CREATE)")
    @PostMapping
    public GenericDataDTO createClientService(@RequestBody ClientServiceDTO clientServiceDTO) {
        return clientServices.createClientService(clientServiceDTO);
    }


    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SYSTEMCONFIG_READ)")
    @GetMapping("/{id}")
    public GenericDataDTO getClientServiceById(@PathVariable Integer id) {
        return clientServices.getClientServiceById(id);
    }



    @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority(T(com.cargosetu.utils.PermissionConstants).SYSTEMCONFIG_UPDATE)")
    @PutMapping("/{id}")
    public GenericDataDTO updateClientService(@PathVariable Integer id, @RequestBody ClientServiceDTO clientServiceDTO) {
        return clientServices.updateClientService(id, clientServiceDTO);
    }
    
}
