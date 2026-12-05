package com.axity.testmanagement.facade.impl;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.axity.testmanagement.commons.dto.TerritoryDto;
import com.axity.testmanagement.commons.request.PaginatedRequestDto;
import com.axity.testmanagement.commons.response.GenericResponseDto;
import com.axity.testmanagement.commons.response.PaginatedResponseDto;
import com.axity.testmanagement.facade.TerritoryFacade;
import com.axity.testmanagement.service.TerritoryService;

/**
 * Class TerritoryFacadeImpl
 * @author username@axity.com
 */
@Service
@Transactional
public class TerritoryFacadeImpl implements TerritoryFacade
{
  @Autowired
  private TerritoryService territoryService;
  /**
   * {@inheritDoc}
   */
  @Override
  public PaginatedResponseDto<TerritoryDto> findTerritorys( PaginatedRequestDto request )
  {
    return this.territoryService.findTerritorys( request );
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public GenericResponseDto<TerritoryDto> find( Integer id )
  {
    return this.territoryService.find( id );
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public GenericResponseDto<TerritoryDto> create( TerritoryDto dto )
  {
    return this.territoryService.create( dto );
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public GenericResponseDto<Boolean> update( TerritoryDto dto )
  {
    return this.territoryService.update( dto );
  }

  /**
   * {@inheritDoc}
   */
  @Override
  public GenericResponseDto<Boolean> delete( Integer id )
  {
    return this.territoryService.delete( id );
  }
}
