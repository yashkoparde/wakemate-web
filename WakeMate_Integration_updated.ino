const int RED_LED = 7;
const int BUZZER = 8;
const int RESET_BUTTON = 2;

String command = "";
String currentState = "NORMAL";

unsigned long previousBuzzerTime = 0;
bool buzzerState = false;

const unsigned long BUZZER_ON_TIME = 300;
const unsigned long BUZZER_OFF_TIME = 500;

// Button debounce variables
bool lastButtonReading = HIGH;
bool stableButtonState = HIGH;
unsigned long buttonLastChange = 0;
const unsigned long DEBOUNCE_MS = 40;

void setState(String newState) {
  if (newState != "NORMAL" &&
      newState != "CAMERA_OFF" &&
      newState != "WARNING" &&
      newState != "ALARM") {
    return;
  }

  currentState = newState;
  previousBuzzerTime = millis();
  buzzerState = false;

  if (currentState == "NORMAL") {
    digitalWrite(RED_LED, LOW);
    digitalWrite(BUZZER, LOW);
  }
  else if (currentState == "CAMERA_OFF") {
    // LED indicates that the face/camera is unavailable.
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, LOW);
  }
  else if (currentState == "WARNING") {
    // LED must also be ON while the intermittent buzzer is active.
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, LOW);
  }
  else if (currentState == "ALARM") {
    // Continuous alarm: LED and buzzer stay ON.
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, HIGH);
    buzzerState = true;
  }
}

void readPythonCommand() {
  while (Serial.available() > 0) {
    char received = Serial.read();

    if (received == '\n') {
      command.trim();

      if (command.length() > 0) {
        setState(command);
        Serial.print("STATE: ");
        Serial.println(currentState);
      }

      command = "";
    }
    else if (received != '\r') {
      if (command.length() < 30) {
        command += received;
      } else {
        command = "";
      }
    }
  }
}

void warningBuzzer() {
  if (currentState != "WARNING") {
    return;
  }

  unsigned long now = millis();

  unsigned long interval = buzzerState
      ? BUZZER_ON_TIME
      : BUZZER_OFF_TIME;

  if (now - previousBuzzerTime >= interval) {
    buzzerState = !buzzerState;

    // LED remains ON throughout the warning pattern.
    digitalWrite(RED_LED, HIGH);
    digitalWrite(BUZZER, buzzerState ? HIGH : LOW);

    previousBuzzerTime = now;
  }
}

void checkResetButton() {
  bool reading = digitalRead(RESET_BUTTON);

  if (reading != lastButtonReading) {
    lastButtonReading = reading;
    buttonLastChange = millis();
  }

  if (millis() - buttonLastChange >= DEBOUNCE_MS) {
    if (reading != stableButtonState) {
      stableButtonState = reading;

      // INPUT_PULLUP: LOW means the button is pressed.
      if (stableButtonState == LOW &&
          (currentState == "ALARM" || currentState == "WARNING")) {

        setState("NORMAL");

        // Python receives this message and clears alert counters.
        Serial.println("RESET");
      }
    }
  }
}

void setup() {
  pinMode(RED_LED, OUTPUT);
  pinMode(BUZZER, OUTPUT);
  pinMode(RESET_BUTTON, INPUT_PULLUP);

  digitalWrite(RED_LED, LOW);
  digitalWrite(BUZZER, LOW);

  Serial.begin(9600);
  setState("NORMAL");

  Serial.println("WAKE MATE READY");
}

void loop() {
  readPythonCommand();
  checkResetButton();
  warningBuzzer();
}
