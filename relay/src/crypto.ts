import crypto from 'node:crypto';

export function sha256Hex(value: string): string {
  return crypto.createHash('sha256').update(value, 'utf8').digest('hex');
}

export function constantTimeEqual(a: string, b: string): boolean {
  const digestA = crypto.createHash('sha256').update(a, 'utf8').digest();
  const digestB = crypto.createHash('sha256').update(b, 'utf8').digest();
  return crypto.timingSafeEqual(digestA, digestB);
}

export function generateRandomSecret(byteLength = 32): string {
  return crypto.randomBytes(byteLength).toString('base64url');
}

export function generateDeviceId(): string {
  return `dev_${crypto.randomBytes(12).toString('hex')}`;
}

export function generateLeaseId(): string {
  return `lease_${crypto.randomBytes(16).toString('hex')}`;
}
