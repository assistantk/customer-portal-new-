import { describe, expect, it } from 'vitest';
import { getHttpsUpgradeUrl, isSecureApiTransport } from './api-config';

describe('isSecureApiTransport', () => {
  it('accepts relative same-origin APIs only on HTTPS pages', () => {
    expect(isSecureApiTransport('https://portal.example.org/login', '/FreightCodeApi/api'))
      .toBe(true);
    expect(isSecureApiTransport('http://portal.example.org/login', '/FreightCodeApi/api'))
      .toBe(false);
  });

  it('rejects absolute HTTP API URLs from HTTPS pages', () => {
    expect(isSecureApiTransport('https://portal.example.org/login', 'http://api.example.org/api'))
      .toBe(false);
  });
});

describe('getHttpsUpgradeUrl', () => {
  it('upgrades a standard HTTP origin while preserving the requested URL', () => {
    expect(getHttpsUpgradeUrl('http://portal.example.org/FreightCode/login?next=%2Fhome#form'))
      .toBe('https://portal.example.org/FreightCode/login?next=%2Fhome#form');
  });

  it('does not guess HTTPS ports for non-standard HTTP deployments', () => {
    expect(getHttpsUpgradeUrl('http://portal.example.org:7001/FreightCode/login'))
      .toBeNull();
  });

  it('does not redirect a URL that is already HTTPS', () => {
    expect(getHttpsUpgradeUrl('https://portal.example.org/FreightCode/login'))
      .toBeNull();
  });
});
