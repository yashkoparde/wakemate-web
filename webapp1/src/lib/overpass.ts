import type { PullOverSpot, PullOverTier } from '../types';

const OVERPASS_ENDPOINTS = [
  'https://overpass-api.de/api/interpreter',
  'https://overpass.kumi.systems/api/interpreter',
];

export function haversineMeters(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const R = 6371000;
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
  return Math.round(R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a)));
}

interface OverpassElement {
  id: number;
  type: string;
  lat?: number;
  lon?: number;
  center?: { lat: number; lon: number };
  tags?: Record<string, string>;
}

function classifyElement(tags: Record<string, string> | undefined): { category: string; osmTag: string; defaultName: string } {
  if (!tags) return { category: 'Pull-Over', osmTag: 'parking', defaultName: 'Safe Pull-Over Spot' };
  if (tags.highway === 'rest_area') return { category: 'Rest Area', osmTag: 'highway=rest_area', defaultName: 'Highway Rest Area' };
  if (tags.highway === 'services') return { category: 'Service Plaza', osmTag: 'highway=services', defaultName: 'Service Area' };
  if (tags.highway === 'layby') return { category: 'Lay-by', osmTag: 'highway=layby', defaultName: 'Roadside Lay-by' };
  if (tags.amenity === 'fuel') return { category: 'Fuel Station', osmTag: 'amenity=fuel', defaultName: 'Fuel Station' };
  if (tags.amenity === 'parking') return { category: 'Parking Bay', osmTag: 'amenity=parking', defaultName: 'Public Parking' };
  if (tags.leisure === 'park') return { category: 'Park Turnout', osmTag: 'leisure=park', defaultName: 'Park Edge Parking' };
  return { category: 'Pull-Over', osmTag: 'pull_over', defaultName: 'Safe Pull-Over' };
}

/**
 * Selects up to 3 color-coded pull-over tiers within 1 km:
 * - Green (near): closest safe spot
 * - Amber (medium): mid-range spot
 * - Blue (far): farthest spot within 1 km
 */
function pickThreeTiers(candidates: Omit<PullOverSpot, 'tier'>[]): PullOverSpot[] {
  const within1Km = candidates
    .filter((c) => c.distanceMeters >= 20 && c.distanceMeters <= 1000)
    .sort((a, b) => a.distanceMeters - b.distanceMeters);

  // Deduplicate spots that are within 55m of each other
  const deduped: Omit<PullOverSpot, 'tier'>[] = [];
  for (const spot of within1Km) {
    const tooClose = deduped.some((existing) => haversineMeters(existing.lat, existing.lng, spot.lat, spot.lng) < 55);
    if (!tooClose) deduped.push(spot);
  }

  if (deduped.length === 0) return [];
  if (deduped.length === 1) {
    return [{ ...deduped[0], tier: 'near' }];
  }
  if (deduped.length === 2) {
    return [
      { ...deduped[0], tier: 'near' },
      { ...deduped[1], tier: 'far' },
    ];
  }

  const near = deduped[0];
  const far = deduped[deduped.length - 1];
  const midTarget = (near.distanceMeters + far.distanceMeters) / 2;

  let medium = deduped[1];
  let bestMidDiff = Infinity;
  for (let i = 1; i < deduped.length - 1; i++) {
    const diff = Math.abs(deduped[i].distanceMeters - midTarget);
    if (diff < bestMidDiff) {
      bestMidDiff = diff;
      medium = deduped[i];
    }
  }

  const tiers: Array<{ spot: Omit<PullOverSpot, 'tier'>; tier: PullOverTier }> = [
    { spot: near, tier: 'near' },
    { spot: medium, tier: 'medium' },
    { spot: far, tier: 'far' },
  ];

  return tiers.map(({ spot, tier }) => ({ ...spot, tier }));
}

function buildFallbackSpots(lat: number, lng: number): PullOverSpot[] {
  const cosLat = Math.max(0.2, Math.cos((lat * Math.PI) / 180));
  const offset = (northMeters: number, eastMeters: number) => ({
    lat: lat + northMeters / 111320,
    lng: lng + eastMeters / (111320 * cosLat),
  });

  const nearPos = offset(180, 120);
  const medPos = offset(440, -290);
  const farPos = offset(760, 490);

  return [
    {
      id: 'fallback-near',
      name: 'Nearest Roadside Bay (Offline Estimate)',
      category: 'Lay-by',
      osmTag: 'highway=layby',
      lat: nearPos.lat,
      lng: nearPos.lng,
      distanceMeters: haversineMeters(lat, lng, nearPos.lat, nearPos.lng),
      tier: 'near',
      isEstimatedFallback: true,
    },
    {
      id: 'fallback-medium',
      name: 'Mid-Range Fuel / Parking (Offline Estimate)',
      category: 'Fuel Station',
      osmTag: 'amenity=fuel',
      lat: medPos.lat,
      lng: medPos.lng,
      distanceMeters: haversineMeters(lat, lng, medPos.lat, medPos.lng),
      tier: 'medium',
      isEstimatedFallback: true,
    },
    {
      id: 'fallback-far',
      name: 'Rest Area Turnout (Offline Estimate)',
      category: 'Rest Area',
      osmTag: 'highway=rest_area',
      lat: farPos.lat,
      lng: farPos.lng,
      distanceMeters: haversineMeters(lat, lng, farPos.lat, farPos.lng),
      tier: 'far',
      isEstimatedFallback: true,
    },
  ];
}

export interface PullOverQueryResult {
  spots: PullOverSpot[];
  source: 'overpass' | 'fallback';
  totalCandidatesFound: number;
}

export async function fetchPullOverSpotsWithin1Km(lat: number, lng: number): Promise<PullOverQueryResult> {
  const query = `
    [out:json][timeout:10];
    (
      nwr["highway"="rest_area"](around:1000,${lat},${lng});
      nwr["highway"="services"](around:1000,${lat},${lng});
      nwr["highway"="layby"](around:1000,${lat},${lng});
      nwr["amenity"="fuel"](around:1000,${lat},${lng});
      nwr["amenity"="parking"](around:1000,${lat},${lng});
      nwr["leisure"="park"](around:1000,${lat},${lng});
    );
    out center 40;
  `;

  for (const endpoint of OVERPASS_ENDPOINTS) {
    try {
      const controller = new AbortController();
      const timer = window.setTimeout(() => controller.abort(), 9000);

      const response = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded;charset=UTF-8' },
        body: `data=${encodeURIComponent(query)}`,
        signal: controller.signal,
      });

      window.clearTimeout(timer);

      if (!response.ok) continue;
      const data = (await response.json()) as { elements?: OverpassElement[] };
      const elements = data.elements ?? [];

      const candidates: Omit<PullOverSpot, 'tier'>[] = [];
      for (const el of elements) {
        const elLat = el.lat ?? el.center?.lat;
        const elLng = el.lon ?? el.center?.lon;
        if (typeof elLat !== 'number' || typeof elLng !== 'number') continue;

        const { category, osmTag, defaultName } = classifyElement(el.tags);
        const name = el.tags?.name || el.tags?.brand || el.tags?.operator || defaultName;
        const distanceMeters = haversineMeters(lat, lng, elLat, elLng);
        candidates.push({
          id: `${el.type}-${el.id}`,
          name,
          category,
          osmTag,
          lat: elLat,
          lng: elLng,
          distanceMeters,
        });
      }

      const tiered = pickThreeTiers(candidates);
      if (tiered.length > 0) {
        return {
          spots: tiered,
          source: 'overpass',
          totalCandidatesFound: candidates.length,
        };
      }
    } catch {
      // Try next Overpass mirror
    }
  }

  return {
    spots: buildFallbackSpots(lat, lng),
    source: 'fallback',
    totalCandidatesFound: 0,
  };
}

export function buildTurnByTurnUrl(
  originLat: number,
  originLng: number,
  destLat: number,
  destLng: number,
  provider: 'google' | 'apple' = 'google'
): string {
  if (provider === 'apple') {
    return `https://maps.apple.com/?saddr=${originLat.toFixed(6)},${originLng.toFixed(6)}&daddr=${destLat.toFixed(6)},${destLng.toFixed(6)}&dirflg=d`;
  }
  return `https://www.google.com/maps/dir/?api=1&origin=${originLat.toFixed(6)},${originLng.toFixed(6)}&destination=${destLat.toFixed(6)},${destLng.toFixed(6)}&travelmode=driving`;
}
