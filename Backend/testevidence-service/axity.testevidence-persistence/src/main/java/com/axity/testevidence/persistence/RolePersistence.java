package com.axity.testevidence.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.axity.testevidence.model.RoleDO;

/**
 * Persistence interface of  de {@link com.axity.testevidence.model.RoleDO}
 * 
 * @author username@axity.com
 */
@Repository
public interface RolePersistence extends JpaRepository<RoleDO, Integer>
{
  // Agregar consultas personalizadas
}
