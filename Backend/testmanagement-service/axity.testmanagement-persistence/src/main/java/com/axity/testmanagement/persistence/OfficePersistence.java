package com.axity.testmanagement.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.axity.testmanagement.model.OfficeDO;

/**
 * Persistence interface of  de {@link com.axity.testmanagement.model.OfficeDO}
 * 
 * @author username@axity.com
 */
@Repository
public interface OfficePersistence extends JpaRepository<OfficeDO, Integer>
{
  // Agregar consultas personalizadas
}
