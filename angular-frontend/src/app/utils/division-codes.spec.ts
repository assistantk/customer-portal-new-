import { describe, it, expect } from 'vitest';
import {
  DIVISIONS_BY_ZONE,
  RAILWAY_DIVISIONS,
  getDivisionFormSelection,
  isValidDivisionCode
} from './division-codes';

describe('division-codes', () => {
  // Zones/divisions that were missing compared with the RBS zone list.
  const addedDivisions: Array<{ code: string; zone: string; option: string }> = [
    { code: 'WAT', zone: 'East Coast Railway (ECOR)', option: 'Waltair (WAT)' },
    { code: 'JAT', zone: 'Northern Railway (NR)', option: 'Jammu (JAT)' },
    { code: 'KAWR', zone: 'Konkan Railway (KRCL)', option: 'Karwar (KAWR)' },
    { code: 'RN', zone: 'Konkan Railway (KRCL)', option: 'Ratnagiri (RN)' },
    { code: 'EDFC', zone: 'Dedicated Freight Corridor (DFCR)', option: 'Eastern Dedicated Freight Corridor (EDFC)' },
    { code: 'WDFC', zone: 'Dedicated Freight Corridor (DFCR)', option: 'Western Dedicated Freight Corridor (WDFC)' },
    { code: 'HOM', zone: 'Chennai Port Trust Railway (CP)', option: 'Chennai Harbour (HOM)' },
    { code: 'C', zone: 'Kolkata Port Trust Railway (CPT)', option: 'Kidderpore Docks (C)' },
    { code: 'BAN', zone: 'Bangladesh Railway (BR)', option: 'Bangladesh (BAN)' },
    { code: 'NEP', zone: 'Nepal Railway (NPLR)', option: 'Nepal (NEP)' },
    { code: 'LHR', zone: 'Pakistan Railway (PR)', option: 'Lahore (LHR)' }
  ];

  it('lists all 25 RBS zones for the form dropdown', () => {
    expect(Object.keys(DIVISIONS_BY_ZONE).length).toBe(25);
  });

  it('accepts the added division codes on the login screen', () => {
    addedDivisions.forEach(({ code }) => expect(isValidDivisionCode(code)).toBe(true));
  });

  it('maps each added division code to its zone and form option', () => {
    addedDivisions.forEach(({ code, zone, option }) => {
      expect(getDivisionFormSelection(code)).toEqual({ zone, division: option });
      expect(DIVISIONS_BY_ZONE[zone]).toContain(option);
    });
  });

  it('keeps division codes unique so login resolves one zone per code', () => {
    const codes = RAILWAY_DIVISIONS.map(d => d.code.toUpperCase());
    expect(new Set(codes).size).toBe(codes.length);
  });
});
