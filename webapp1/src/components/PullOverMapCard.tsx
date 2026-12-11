import { useEffect, useMemo, useRef } from 'react';
import L from 'leaflet';
import {
  Crosshair,
  Loader2,
  Maximize2,
  Minimize2,
  Navigation,
  RefreshCw,
} from 'lucide-react';
import type { GeoCoords, PullOverSpot, PullOverTier } from '../types';
import { buildTurnByTurnUrl } from '../lib/overpass';

interface PullOverMapCardProps {
  coords: GeoCoords;
  spots: PullOverSpot[];
  selectedSpotId: string | null;
  onSelectSpot: (id: string) => void;
  loadingSpots: boolean;
  spotsSource: 'overpass' | 'fallback';
  expanded: boolean;
  onToggleExpand: () => void;
  onRelocate: () => void;
  onRefreshSpots: () => void;
}

const TIER_META: Record<
  PullOverTier,
  { label: string; color: string; dotClass: string; activeBorder: string; rangeLabel: string }
> = {
  near: {
    label: 'Near',
    color: '#22c55e',
    dotClass: 'bg-emerald-500',
    activeBorder: 'border-emerald-500/60 bg-emerald-500/10',
    rangeLabel: 'Closest',
  },
  medium: {
    label: 'Medium',
    color: '#f59e0b',
    dotClass: 'bg-amber-500',
    activeBorder: 'border-amber-500/60 bg-amber-500/10',
    rangeLabel: 'Mid-range',
  },
  far: {
    label: 'Up to 1 km',
    color: '#3b82f6',
    dotClass: 'bg-blue-500',
    activeBorder: 'border-blue-500/60 bg-blue-500/10',
    rangeLabel: '≤ 1 km',
  },
};

function createVehicleIcon(): L.DivIcon {
  return L.divIcon({
    className: 'wakemate-vehicle-marker',
    iconSize: [28, 28],
    iconAnchor: [14, 14],
    html: `
      <div style="position:relative;width:28px;height:28px;display:flex;align-items:center;justify-content:center;">
        <div style="position:absolute;inset:0;border-radius:9999px;background:rgba(52,211,153,0.22);border:1.5px solid rgba(52,211,153,0.75);"></div>
        <div style="width:11px;height:11px;border-radius:9999px;background:#34d399;border:2px solid #000;box-shadow:0 0 12px rgba(52,211,153,0.9);"></div>
      </div>
    `,
  });
}

function createSpotIcon(tier: PullOverTier, selected: boolean): L.DivIcon {
  const { color } = TIER_META[tier];
  const size = selected ? 26 : 20;
  return L.divIcon({
    className: 'wakemate-spot-marker',
    iconSize: [size, size],
    iconAnchor: [size / 2, size / 2],
    html: `
      <div style="
        width:${size}px;
        height:${size}px;
        border-radius:9999px;
        background:${color};
        border:${selected ? '3px solid #ffffff' : '2px solid #000000'};
        box-shadow:0 0 ${selected ? '16px' : '8px'} ${color}aa;
        display:flex;
        align-items:center;
        justify-content:center;
      ">
        <div style="width:5px;height:5px;border-radius:9999px;background:#000000;opacity:0.75;"></div>
      </div>
    `,
  });
}

export function PullOverMapCard({
  coords,
  spots,
  selectedSpotId,
  onSelectSpot,
  loadingSpots,
  spotsSource,
  expanded,
  onToggleExpand,
  onRelocate,
  onRefreshSpots,
}: PullOverMapCardProps) {
  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const vehicleMarkerRef = useRef<L.Marker | null>(null);
  const radiusCircleRef = useRef<L.Circle | null>(null);
  const spotLayerRef = useRef<L.LayerGroup | null>(null);
  const routePolylineRef = useRef<L.Polyline | null>(null);

  const selectedSpot = useMemo(
    () => spots.find((s) => s.id === selectedSpotId) ?? spots[0] ?? null,
    [spots, selectedSpotId]
  );

  // Initialize Leaflet map once
  useEffect(() => {
    const container = mapContainerRef.current;
    if (!container || mapRef.current) return;

    const map = L.map(container, {
      center: [coords.lat, coords.lng],
      zoom: 15,
      zoomControl: false,
      attributionControl: true,
    });

    L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', {
      subdomains: 'abcd',
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap &copy; CARTO',
    }).addTo(map);

    radiusCircleRef.current = L.circle([coords.lat, coords.lng], {
      radius: 1000,
      color: 'rgba(148, 163, 184, 0.25)',
      weight: 1,
      dashArray: '4 6',
      fillColor: '#0f172a',
      fillOpacity: 0.08,
    }).addTo(map);

    vehicleMarkerRef.current = L.marker([coords.lat, coords.lng], {
      icon: createVehicleIcon(),
      zIndexOffset: 500,
    }).addTo(map);

    spotLayerRef.current = L.layerGroup().addTo(map);
    mapRef.current = map;

    return () => {
      map.remove();
      mapRef.current = null;
      vehicleMarkerRef.current = null;
      radiusCircleRef.current = null;
      spotLayerRef.current = null;
      routePolylineRef.current = null;
    };
  }, []);

  // Re-invalidate map size when expanded/collapsed
  useEffect(() => {
    const timer = window.setTimeout(() => {
      mapRef.current?.invalidateSize();
    }, 220);
    return () => window.clearTimeout(timer);
  }, [expanded]);

  // Sync live vehicle marker & 1km radius ring
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;

    vehicleMarkerRef.current?.setLatLng([coords.lat, coords.lng]);
    radiusCircleRef.current?.setLatLng([coords.lat, coords.lng]);
    map.setView([coords.lat, coords.lng], map.getZoom(), { animate: true });
  }, [coords.lat, coords.lng]);

  // Render 3-tier color-coded pull-over markers & real-time dashed polyline to selected spot
  useEffect(() => {
    const map = mapRef.current;
    const layerGroup = spotLayerRef.current;
    if (!map || !layerGroup) return;

    layerGroup.clearLayers();
    if (routePolylineRef.current) {
      routePolylineRef.current.remove();
      routePolylineRef.current = null;
    }

    spots.forEach((spot) => {
      const isSelected = selectedSpot?.id === spot.id;
      const marker = L.marker([spot.lat, spot.lng], {
        icon: createSpotIcon(spot.tier, isSelected),
        zIndexOffset: isSelected ? 400 : 200,
      });

      marker.bindTooltip(`${spot.name} · ${spot.distanceMeters} m`, {
        direction: 'top',
        offset: [0, -10],
      });

      marker.on('click', () => onSelectSpot(spot.id));
      marker.addTo(layerGroup);
    });

    if (selectedSpot) {
      const tierColor = TIER_META[selectedSpot.tier].color;
      routePolylineRef.current = L.polyline(
        [
          [coords.lat, coords.lng],
          [selectedSpot.lat, selectedSpot.lng],
        ],
        {
          color: tierColor,
          weight: 3,
          opacity: 0.9,
          dashArray: '8 8',
          lineCap: 'round',
        }
      ).addTo(map);
    }
  }, [spots, selectedSpot, coords.lat, coords.lng, onSelectSpot]);

  const handleRecenterClick = () => {
    mapRef.current?.setView([coords.lat, coords.lng], 15, { animate: true });
    onRelocate();
  };

  const navGoogleUrl = selectedSpot
    ? buildTurnByTurnUrl(coords.lat, coords.lng, selectedSpot.lat, selectedSpot.lng, 'google')
    : null;

  return (
    <section
      aria-label="Live GPS and 3-tier pull-over map"
      className={`rounded-2xl bg-[#0B0D12] border border-white/10 overflow-hidden flex flex-col ${
        expanded ? 'fixed inset-3 z-40 shadow-2xl' : 'h-full'
      }`}
    >
      {/* Header Row */}
      <div className="flex items-center justify-between gap-3 px-4 py-3 border-b border-white/8 bg-[#0B0D12]">
        <div className="min-w-0">
          <div className="flex items-center gap-2">
            <h2 className="font-display text-sm sm:text-base font-semibold text-zinc-100 whitespace-nowrap">
              3-Tier Pull-Over Map
            </h2>
            {loadingSpots && <Loader2 className="h-3.5 w-3.5 animate-spin text-emerald-400 shrink-0" />}
          </div>
          <div className="flex items-center gap-1.5 text-xs text-zinc-400 mt-0.5 truncate">
            <span className="telemetry-num">
              {coords.lat.toFixed(4)}, {coords.lng.toFixed(4)}
            </span>
            <span aria-hidden="true">·</span>
            <span>{coords.source === 'gps' ? 'Live GPS' : 'Demo GPS'}</span>
            <span aria-hidden="true">·</span>
            <span>{spotsSource === 'overpass' ? 'OpenStreetMap 1 km' : 'Offline Fallback'}</span>
          </div>
        </div>

        <div className="flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={handleRecenterClick}
            title="Relocate to live vehicle position"
            className="min-h-[40px] min-w-[40px] px-2.5 rounded-xl bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-zinc-200 flex items-center justify-center gap-1.5 text-xs font-medium transition-colors cursor-pointer whitespace-nowrap"
          >
            <Crosshair className="h-4 w-4 text-emerald-400" />
            <span className="hidden sm:inline">Relocate</span>
          </button>
          <button
            type="button"
            onClick={onRefreshSpots}
            title="Refresh pull-over spots within 1 km"
            className="min-h-[40px] min-w-[40px] rounded-xl bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-zinc-300 flex items-center justify-center transition-colors cursor-pointer"
          >
            <RefreshCw className={`h-4 w-4 ${loadingSpots ? 'animate-spin' : ''}`} />
          </button>
          <button
            type="button"
            onClick={onToggleExpand}
            title={expanded ? 'Collapse map' : 'Expand map'}
            className="min-h-[40px] min-w-[40px] rounded-xl bg-zinc-900 hover:bg-zinc-800 border border-white/10 text-zinc-300 flex items-center justify-center transition-colors cursor-pointer"
          >
            {expanded ? <Minimize2 className="h-4 w-4" /> : <Maximize2 className="h-4 w-4" />}
          </button>
        </div>
      </div>

      {/* Interactive Leaflet Map Canvas */}
      <div className={`relative w-full ${expanded ? 'flex-1 min-h-[300px]' : 'h-[235px] sm:h-[260px] lg:flex-1 lg:min-h-[280px]'}`}>
        <div ref={mapContainerRef} className="h-full w-full" />

        {/* Live Selected Distance Floating Readout */}
        {selectedSpot && (
          <div className="pointer-events-none absolute left-3 bottom-3 z-[400] rounded-xl bg-black/85 border border-white/15 backdrop-blur-md px-3 py-2">
            <div className="flex items-center gap-2 text-xs">
              <span
                className={`h-2 w-2 rounded-full ${TIER_META[selectedSpot.tier].dotClass}`}
                aria-hidden="true"
              />
              <span className="font-medium text-zinc-100 max-w-[180px] truncate">
                {selectedSpot.name}
              </span>
              <span aria-hidden="true" className="text-zinc-500">·</span>
              <span className="telemetry-num font-semibold text-white">
                {selectedSpot.distanceMeters} m
              </span>
            </div>
          </div>
        )}
      </div>

      {/* 3-Tier Spot Selector List + Turn-by-Turn Navigate Action */}
      <div className="border-t border-white/8 bg-[#0B0D12] p-3.5 space-y-3">
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-2">
          {spots.map((spot) => {
            const meta = TIER_META[spot.tier];
            const isSelected = selectedSpot?.id === spot.id;
            return (
              <button
                key={spot.id}
                type="button"
                onClick={() => {
                  onSelectSpot(spot.id);
                  mapRef.current?.panTo([spot.lat, spot.lng], { animate: true });
                }}
                className={`min-h-[54px] text-left rounded-xl border px-3 py-2 transition-colors cursor-pointer ${
                  isSelected
                    ? meta.activeBorder
                    : 'border-white/8 bg-black/50 hover:bg-zinc-900/80'
                }`}
              >
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-1.5 min-w-0">
                    <span className={`h-2 w-2 rounded-full shrink-0 ${meta.dotClass}`} aria-hidden="true" />
                    <span className="text-[11px] font-medium text-zinc-300 whitespace-nowrap">
                      {meta.label}
                    </span>
                  </div>
                  <span className="telemetry-num text-xs font-semibold text-white whitespace-nowrap">
                    {spot.distanceMeters} m
                  </span>
                </div>
                <p className="text-xs font-medium text-zinc-100 truncate mt-1">{spot.name}</p>
                <p className="text-[11px] text-zinc-500 truncate">{spot.category}</p>
              </button>
            );
          })}
        </div>

        {/* Turn-by-Turn Navigate CTA */}
        <div className="flex items-center justify-between gap-3 pt-0.5">
          <div className="min-w-0 text-xs text-zinc-400">
            {selectedSpot ? (
              <span className="truncate block">
                Route to <strong className="text-zinc-200 font-medium">{selectedSpot.name}</strong> ({selectedSpot.distanceMeters} m)
              </span>
            ) : (
              <span>Searching pull-over spots within 1 km…</span>
            )}
          </div>
          {navGoogleUrl && (
            <a
              href={navGoogleUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="min-h-[44px] px-4 rounded-xl bg-emerald-500 hover:bg-emerald-400 text-black font-semibold text-xs sm:text-sm flex items-center gap-2 transition-colors whitespace-nowrap shrink-0 active:scale-[0.98]"
            >
              <Navigation className="h-4 w-4" />
              Navigate
            </a>
          )}
        </div>
      </div>
    </section>
  );
}
