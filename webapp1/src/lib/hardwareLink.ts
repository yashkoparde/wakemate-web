import type { HardwareCommand, HardwareConnectionMode, SerialLogEntry } from '../types';

// Standard BLE UART service UUIDs (Nordic UART + HM-10 / HC-05 BLE bridges)
const BLE_UART_SERVICES = [
  '6e400001-b5a3-f393-e0a9-e50e24dcca9e', // Nordic UART Service
  '0000ffe0-0000-1000-8000-00805f9b34fb', // HM-10 / JDY-08 Serial BLE
];

const NORDIC_TX_CHAR = '6e400002-b5a3-f393-e0a9-e50e24dcca9e';
const NORDIC_RX_CHAR = '6e400003-b5a3-f393-e0a9-e50e24dcca9e';
const HM10_RW_CHAR = '0000ffe1-0000-1000-8000-00805f9b34fb';

export interface HardwareState {
  mode: HardwareConnectionMode;
  deviceName: string | null;
  redLedOn: boolean;
  buzzerMode: 'OFF' | 'INTERMITTENT' | 'CONTINUOUS';
  lastCommandSent: HardwareCommand | null;
  logs: SerialLogEntry[];
}

type HardwareListener = (state: HardwareState) => void;
type ResetCallback = () => void;

interface WebSerialPort {
  open(options: { baudRate: number; dataBits?: number; stopBits?: number; parity?: 'none' | 'even' | 'odd' }): Promise<void>;
  close(): Promise<void>;
  readable?: ReadableStream<Uint8Array>;
  writable?: WritableStream<Uint8Array>;
  getInfo?: () => { usbVendorId?: number; usbProductId?: number };
}

interface WebSerialNavigator extends Navigator {
  serial?: {
    getPorts(): Promise<WebSerialPort[]>;
    requestPort(): Promise<WebSerialPort>;
  };
  bluetooth?: {
    requestDevice(options: {
      acceptAllDevices?: boolean;
      filters?: Array<{ services?: string[]; namePrefix?: string }>;
      optionalServices?: string[];
    }): Promise<{
      name?: string;
      gatt?: {
        connect(): Promise<{
          getPrimaryService(uuid: string): Promise<{
            getCharacteristic(uuid: string): Promise<{
              writeValue(value: BufferSource): Promise<void>;
              startNotifications(): Promise<unknown>;
              addEventListener(type: string, listener: (ev: Event) => void): void;
            }>;
          }>;
        }>;
        disconnect(): void;
      };
      addEventListener(type: string, listener: () => void): void;
    }>;
  };
}

export const ARDUINO_FIRMWARE_SKETCH = `// WakeMate Arduino Safety Controller (USB OTG 9600 baud 8N1 + HC-05/BLE)
// Pin 2: Physical RESET_BUTTON (INPUT_PULLUP -> GND)
// Pin 8: RED_LED (220 ohm resistor)
// Pin 9: ACTIVE BUZZER

const int RESET_BUTTON = 2;
const int RED_LED = 8;
const int BUZZER = 9;

String rxBuffer = "";
String activeState = "NORMAL";
unsigned long lastBeepMs = 0;
bool beepHigh = false;
int lastButtonReading = HIGH;

void setup() {
  Serial.begin(9600);
  pinMode(RESET_BUTTON, INPUT_PULLUP);
  pinMode(RED_LED, OUTPUT);
  pinMode(BUZZER, OUTPUT);
  applyOutputs();
}

void loop() {
  // Read line-delimited commands: NORMAL\\n, WARNING\\n, ALARM\\n, CAMERA_OFF\\n
  while (Serial.available() > 0) {
    char c = (char)Serial.read();
    if (c == '\\n') {
      rxBuffer.trim();
      if (rxBuffer.length() > 0) {
        activeState = rxBuffer;
        applyOutputs();
      }
      rxBuffer = "";
    } else {
      rxBuffer += c;
    }
  }

  // Intermittent buzzer pattern during WARNING
  if (activeState == "WARNING") {
    unsigned long now = millis();
    if (now - lastBeepMs >= 260) {
      lastBeepMs = now;
      beepHigh = !beepHigh;
      digitalWrite(BUZZER, beepHigh ? HIGH : LOW);
    }
  }

  // Physical RESET_BUTTON (Pin 2) clears ALARM and notifies WakeMate phone
  int btn = digitalRead(RESET_BUTTON);
  if (lastButtonReading == HIGH && btn == LOW) {
    delay(40);
    if (digitalRead(RESET_BUTTON) == LOW) {
      activeState = "NORMAL";
      applyOutputs();
      Serial.print("RESET\\n");
    }
  }
  lastButtonReading = btn;
}

void applyOutputs() {
  if (activeState == "ALARM") {
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, HIGH);
  } else if (activeState == "CAMERA_OFF") {
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, LOW);
  } else if (activeState == "WARNING") {
    digitalWrite(RED_LED, LOW);
    digitalWrite(BUZZER, HIGH);
    lastBeepMs = millis();
    beepHigh = true;
  } else {
    digitalWrite(RED_LED, LOW);
    digitalWrite(BUZZER, LOW);
  }
}`;

export class ArduinoHardwareLink {
  private state: HardwareState = {
    mode: 'disconnected',
    deviceName: null,
    redLedOn: false,
    buzzerMode: 'OFF',
    lastCommandSent: null,
    logs: [],
  };

  private listeners = new Set<HardwareListener>();
  private resetCallbacks = new Set<ResetCallback>();

  private serialPort: WebSerialPort | null = null;
  private serialReader: ReadableStreamDefaultReader<Uint8Array> | null = null;
  private serialWriter: WritableStreamDefaultWriter<Uint8Array> | null = null;
  private serialReading = false;
  private rxBuffer = '';

  private bleDevice: { gatt?: { disconnect(): void } } | null = null;
  private bleTxChar: { writeValue(value: BufferSource): Promise<void> } | null = null;

  private encoder = new TextEncoder();
  private decoder = new TextDecoder();

  subscribe(listener: HardwareListener): () => void {
    this.listeners.add(listener);
    listener(this.state);
    return () => this.listeners.delete(listener);
  }

  onPhysicalReset(cb: ResetCallback): () => void {
    this.resetCallbacks.add(cb);
    return () => this.resetCallbacks.delete(cb);
  }

  getState(): HardwareState {
    return this.state;
  }

  supportsWebSerial(): boolean {
    return typeof navigator !== 'undefined' && Boolean((navigator as WebSerialNavigator).serial);
  }

  supportsWebBluetooth(): boolean {
    return typeof navigator !== 'undefined' && Boolean((navigator as WebSerialNavigator).bluetooth);
  }

  private emit() {
    const snapshot = { ...this.state, logs: [...this.state.logs] };
    this.listeners.forEach((l) => l(snapshot));
  }

  private pushLog(direction: 'TX' | 'RX' | 'SYS', payload: string) {
    const entry: SerialLogEntry = {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      timestamp: Date.now(),
      direction,
      payload,
    };
    this.state = {
      ...this.state,
      logs: [entry, ...this.state.logs].slice(0, 40),
    };
    this.emit();
  }

  private updateLedAndBuzzer(cmd: HardwareCommand) {
    if (cmd === 'ALARM') {
      this.state.redLedOn = true;
      this.state.buzzerMode = 'CONTINUOUS';
    } else if (cmd === 'CAMERA_OFF') {
      this.state.redLedOn = true;
      this.state.buzzerMode = 'OFF';
    } else if (cmd === 'WARNING') {
      this.state.redLedOn = false;
      this.state.buzzerMode = 'INTERMITTENT';
    } else {
      this.state.redLedOn = false;
      this.state.buzzerMode = 'OFF';
    }
    this.state.lastCommandSent = cmd;
  }

  private handleIncomingChunk(text: string) {
    this.rxBuffer += text;
    const lines = this.rxBuffer.split(/\r?\n/);
    this.rxBuffer = lines.pop() ?? '';

    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line) continue;
      this.pushLog('RX', `${line}\\n`);
      if (line.toUpperCase() === 'RESET') {
        this.updateLedAndBuzzer('NORMAL');
        this.emit();
        this.resetCallbacks.forEach((cb) => cb());
      }
    }
  }

  /**
   * Called during Splash initialization to auto-reconnect previously authorized USB OTG serial port.
   */
  async tryAutoReconnect(): Promise<{ connected: boolean; label: string }> {
    const nav = navigator as WebSerialNavigator;
    if (nav.serial) {
      try {
        const ports = await nav.serial.getPorts();
        if (ports.length > 0) {
          await this.openSerialPort(ports[0], 'Arduino USB (Auto-reconnected)');
          return { connected: true, label: 'USB Connected (9600 baud)' };
        }
      } catch {
        // Port busy or unplugged
      }
    }
    return { connected: false, label: 'Tap to connect USB / BLE' };
  }

  async connectUsbSerial(): Promise<{ ok: boolean; error?: string }> {
    const nav = navigator as WebSerialNavigator;
    if (!nav.serial) {
      return {
        ok: false,
        error: 'Web Serial USB OTG requires Chrome/Edge over HTTPS or Android USB-OTG bridge.',
      };
    }

    try {
      await this.disconnect();
      const port = await nav.serial.requestPort();
      const info = port.getInfo?.();
      const name = info?.usbVendorId
        ? `USB Serial (0x${info.usbVendorId.toString(16).toUpperCase()})`
        : 'Arduino USB Serial';
      await this.openSerialPort(port, name);
      return { ok: true };
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'USB pairing cancelled';
      return { ok: false, error: msg };
    }
  }

  private async openSerialPort(port: WebSerialPort, label: string) {
    await port.open({ baudRate: 9600, dataBits: 8, stopBits: 1, parity: 'none' });
    this.serialPort = port;
    if (port.writable) {
      this.serialWriter = port.writable.getWriter();
    }
    this.state = {
      ...this.state,
      mode: 'usb',
      deviceName: label,
    };
    this.pushLog('SYS', `Opened ${label} @ 9600 8N1`);
    this.startSerialReadLoop(port);
    await this.sendCommand('NORMAL');
  }

  private async startSerialReadLoop(port: WebSerialPort) {
    if (!port.readable) return;
    this.serialReading = true;
    this.serialReader = port.readable.getReader();

    try {
      while (this.serialReading) {
        const { value, done } = await this.serialReader.read();
        if (done) break;
        if (value) {
          this.handleIncomingChunk(this.decoder.decode(value, { stream: true }));
        }
      }
    } catch {
      this.pushLog('SYS', 'USB serial link closed');
    } finally {
      this.serialReader?.releaseLock();
      this.serialReader = null;
    }
  }

  async connectBluetooth(): Promise<{ ok: boolean; error?: string }> {
    const nav = navigator as WebSerialNavigator;
    if (!nav.bluetooth) {
      return {
        ok: false,
        error: 'Web Bluetooth requires Chrome/Edge/Bluefy with Bluetooth enabled.',
      };
    }

    try {
      await this.disconnect();
      const device = await nav.bluetooth.requestDevice({
        acceptAllDevices: true,
        optionalServices: BLE_UART_SERVICES,
      });

      const server = await device.gatt?.connect();
      if (!server) {
        return { ok: false, error: 'Could not open GATT connection to BLE module.' };
      }

      let connectedChar = false;
      // Try Nordic UART first, then HM-10 FFE0/FFE1
      try {
        const service = await server.getPrimaryService(BLE_UART_SERVICES[0]);
        const tx = await service.getCharacteristic(NORDIC_TX_CHAR);
        const rx = await service.getCharacteristic(NORDIC_RX_CHAR);
        this.bleTxChar = tx;
        await rx.startNotifications();
        rx.addEventListener('characteristicvaluechanged', (ev: Event) => {
          const target = ev.target as { value?: DataView };
          if (target?.value) {
            this.handleIncomingChunk(this.decoder.decode(target.value));
          }
        });
        connectedChar = true;
      } catch {
        try {
          const service = await server.getPrimaryService(BLE_UART_SERVICES[1]);
          const rw = await service.getCharacteristic(HM10_RW_CHAR);
          this.bleTxChar = rw;
          await rw.startNotifications();
          rw.addEventListener('characteristicvaluechanged', (ev: Event) => {
            const target = ev.target as { value?: DataView };
            if (target?.value) {
              this.handleIncomingChunk(this.decoder.decode(target.value));
            }
          });
          connectedChar = true;
        } catch {
          connectedChar = false;
        }
      }

      if (!connectedChar) {
        device.gatt?.disconnect();
        return { ok: false, error: 'Device paired, but no UART BLE service (FFE0 / Nordic) found.' };
      }

      this.bleDevice = device;
      device.addEventListener('gattserverdisconnected', () => {
        if (this.state.mode === 'ble') {
          this.state = {
            ...this.state,
            mode: 'disconnected',
            deviceName: null,
            redLedOn: false,
            buzzerMode: 'OFF',
          };
          this.pushLog('SYS', 'BLE device disconnected');
        }
      });

      const label = device.name || 'Arduino BLE UART';
      this.state = {
        ...this.state,
        mode: 'ble',
        deviceName: label,
      };
      this.pushLog('SYS', `Connected BLE UART: ${label}`);
      await this.sendCommand('NORMAL');
      return { ok: true };
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Bluetooth pairing cancelled';
      return { ok: false, error: msg };
    }
  }

  /**
   * Virtual Arduino loopback bridge for testing the exact 9600-baud \n protocol
   * (LED/Buzzer + Pin 2 RESET\n) when no physical USB/BLE Arduino is plugged in.
   */
  connectVirtualBench(): void {
    void this.disconnect().then(() => {
      this.state = {
        ...this.state,
        mode: 'virtual',
        deviceName: 'Arduino Bench Link (9600 8N1)',
      };
      this.pushLog('SYS', 'Linked Arduino protocol loopback (Pin 2 / Pin 8 / Pin 9)');
      void this.sendCommand('NORMAL');
    });
  }

  triggerPin2ResetFromBench(): void {
    if (this.state.mode === 'disconnected') return;
    this.handleIncomingChunk('RESET\n');
  }

  async sendCommand(cmd: HardwareCommand): Promise<void> {
    const wireLine = `${cmd}\n`;
    this.updateLedAndBuzzer(cmd);

    if (this.state.mode === 'disconnected') {
      this.emit();
      return;
    }

    const bytes = this.encoder.encode(wireLine);

    if (this.state.mode === 'usb' && this.serialWriter) {
      try {
        await this.serialWriter.write(bytes);
        this.pushLog('TX', `${cmd}\\n`);
      } catch {
        this.pushLog('SYS', `USB TX failed (${cmd})`);
      }
      return;
    }

    if (this.state.mode === 'ble' && this.bleTxChar) {
      try {
        await this.bleTxChar.writeValue(bytes);
        this.pushLog('TX', `${cmd}\\n`);
      } catch {
        this.pushLog('SYS', `BLE TX failed (${cmd})`);
      }
      return;
    }

    if (this.state.mode === 'virtual') {
      this.pushLog('TX', `${cmd}\\n`);
    }
  }

  async disconnect(): Promise<void> {
    this.serialReading = false;
    try {
      await this.serialReader?.cancel();
    } catch {
      // ignore
    }
    try {
      this.serialWriter?.releaseLock();
    } catch {
      // ignore
    }
    try {
      await this.serialPort?.close();
    } catch {
      // ignore
    }
    this.serialPort = null;
    this.serialReader = null;
    this.serialWriter = null;

    try {
      this.bleDevice?.gatt?.disconnect();
    } catch {
      // ignore
    }
    this.bleDevice = null;
    this.bleTxChar = null;

    if (this.state.mode !== 'disconnected') {
      this.state = {
        ...this.state,
        mode: 'disconnected',
        deviceName: null,
        redLedOn: false,
        buzzerMode: 'OFF',
      };
      this.pushLog('SYS', 'Hardware link disconnected');
    }
  }
}

export const hardwareLink = new ArduinoHardwareLink();
