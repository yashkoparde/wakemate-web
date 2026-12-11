import { useMemo, useState } from 'react';
import { Check, Copy, MapPin, MessageCircle, MessageSquare, ShieldAlert, X } from 'lucide-react';
import type { EmergencyContact, GeoCoords, ScreeningState } from '../types';
import {
  buildSmsSosUrl,
  buildWhatsAppSosUrl,
  formatSosMessage,
  getPrimaryContact,
} from '../lib/storage';

interface SosModalProps {
  open: boolean;
  onClose: () => void;
  state: ScreeningState;
  coords: GeoCoords;
  contacts: EmergencyContact[];
  triggeredByAutoSos: boolean;
  onLogSosDispatch: (channel: 'WhatsApp' | 'SMS', contact: EmergencyContact) => void;
}

export function SosModal({
  open,
  onClose,
  state,
  coords,
  contacts,
  triggeredByAutoSos,
  onLogSosDispatch,
}: SosModalProps) {
  const defaultContact = useMemo(() => getPrimaryContact(contacts), [contacts]);
  const [selectedContactId, setSelectedContactId] = useState<string>(defaultContact.id);
  const [copied, setCopied] = useState(false);

  if (!open) return null;

  const activeContact =
    contacts.find((c) => c.id === selectedContactId) ?? defaultContact;

  const message = formatSosMessage(state, coords.lat, coords.lng, new Date());
  const whatsappUrl = buildWhatsAppSosUrl(activeContact.phone, message);
  const smsUrl = buildSmsSosUrl(activeContact.phone, message);

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(message);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch {
      // Clipboard unavailable
    }
  };

  return (
    <div
      role="dialog"
      aria-modal="true"
      aria-label="Dual-Channel Emergency SOS"
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/80 backdrop-blur-sm p-0 sm:p-4"
    >
      <div className="w-full sm:max-w-lg rounded-t-3xl sm:rounded-3xl bg-[#0C0E13] border border-red-500/35 shadow-2xl overflow-hidden">
        {/* Grab handle on mobile */}
        <div className="sm:hidden pt-3 pb-1 flex justify-center">
          <div className="w-10 h-1.5 rounded-full bg-zinc-700" />
        </div>

        {/* Header */}
        <div className="flex items-start justify-between gap-4 px-5 pt-4 pb-3 border-b border-white/8">
          <div className="flex items-center gap-3">
            <div className="h-10 w-10 rounded-xl bg-red-600/20 border border-red-500/40 flex items-center justify-center shrink-0">
              <ShieldAlert className="h-5 w-5 text-red-400" />
            </div>
            <div>
              <h2 className="font-display text-lg font-semibold text-white">
                {triggeredByAutoSos ? 'Auto-SOS Timer Triggered' : 'Dual-Channel Emergency SOS'}
              </h2>
              <p className="text-xs text-zinc-400">
                State: {state} · Live GPS included in alert
              </p>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close SOS panel"
            className="min-h-[44px] min-w-[44px] -mr-2 rounded-xl text-zinc-400 hover:text-white flex items-center justify-center cursor-pointer"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          {/* Contact Selector */}
          {contacts.length > 0 && (
            <div className="space-y-2">
              <p className="text-xs font-medium text-zinc-400">Emergency Recipient</p>
              <div className="flex flex-wrap gap-2">
                {contacts.map((contact) => {
                  const selected = contact.id === activeContact.id;
                  return (
                    <button
                      key={contact.id}
                      type="button"
                      onClick={() => setSelectedContactId(contact.id)}
                      className={`min-h-[44px] px-3.5 py-2 rounded-xl border text-left transition-colors cursor-pointer ${
                        selected
                          ? 'bg-red-500/15 border-red-500/60 text-white'
                          : 'bg-black/60 border-white/10 text-zinc-300 hover:border-white/20'
                      }`}
                    >
                      <div className="text-xs font-medium">{contact.name}</div>
                      <div className="telemetry-num text-xs text-zinc-400">{contact.phone}</div>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* Formatted Message Preview */}
          <div className="rounded-2xl bg-black border border-white/10 p-3.5 space-y-2">
            <div className="flex items-center justify-between gap-2 text-xs text-zinc-400">
              <span className="flex items-center gap-1.5">
                <MapPin className="h-3.5 w-3.5 text-emerald-400" />
                Live GPS: <span className="telemetry-num text-zinc-200">{coords.lat.toFixed(5)}, {coords.lng.toFixed(5)}</span>
              </span>
              <button
                type="button"
                onClick={handleCopy}
                className="min-h-[32px] px-2 text-xs text-zinc-300 hover:text-white flex items-center gap-1 cursor-pointer"
              >
                {copied ? <Check className="h-3.5 w-3.5 text-emerald-400" /> : <Copy className="h-3.5 w-3.5" />}
                {copied ? 'Copied' : 'Copy'}
              </button>
            </div>
            <p className="telemetry-num text-xs leading-relaxed text-zinc-200 break-words">
              {message}
            </p>
          </div>

          {/* Primary WhatsApp + Instant SMS Fallback Actions */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 pt-1">
            <a
              href={whatsappUrl}
              target="_blank"
              rel="noopener noreferrer"
              onClick={() => onLogSosDispatch('WhatsApp', activeContact)}
              className="min-h-[52px] px-4 rounded-2xl bg-emerald-500 hover:bg-emerald-400 text-black font-semibold text-sm flex items-center justify-center gap-2 transition-colors active:scale-[0.98] whitespace-nowrap"
            >
              <MessageCircle className="h-4.5 w-4.5" />
              Send via WhatsApp
            </a>
            <a
              href={smsUrl}
              onClick={() => onLogSosDispatch('SMS', activeContact)}
              className="min-h-[52px] px-4 rounded-2xl bg-red-600 hover:bg-red-500 text-white font-semibold text-sm flex items-center justify-center gap-2 transition-colors active:scale-[0.98] whitespace-nowrap"
            >
              <MessageSquare className="h-4.5 w-4.5" />
              Send SMS Fallback
            </a>
          </div>

          <p className="text-[11px] text-zinc-500 text-center pb-safe">
            WhatsApp opens pre-filled with your live Google Maps pin. Use SMS Fallback if offline or cellular-only.
          </p>
        </div>
      </div>
    </div>
  );
}
