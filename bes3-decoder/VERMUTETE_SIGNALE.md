# Vermutete Signale (nicht implementiert)

| MCSP-ID | Registry-Name | Formel | Einheit |
|---|---|---|---|
| `0x80B4` | `Battery.TOTAL_ENERGY` | `varint / 10` | Wh |
| `0x80C5` | `Battery.INSTANCE_REMAINING_ENERGY_FOR_RIDER` | `varint / 10` | Wh |
| `0x80D9` | `Battery.SYSTEM_TOTAL_ENERGY_FOR_RIDER` | `varint / 10` | Wh |
| `0x80E2` | `Battery.TOTAL_CAPACITY` | `varint / 100` | Ah |
| `0x8288` | `Battery2.STATE_OF_CHARGE` | `varint` | % |
| `0x828B` | `Battery2.PRESENT_PACK_TEMPERATURE` | `varint / 10` | °C |
| `0x8292` | `Battery2.REMAINING_ENERGY` | `varint / 10` | Wh |
| `0x82B4` | `Battery2.TOTAL_ENERGY` | `varint / 10` | Wh |
| `0x82C5` | `Battery2.INSTANCE_REMAINING_ENERGY_FOR_RIDER` | `varint / 10` | Wh |
| `0x82E2` | `Battery2.TOTAL_CAPACITY` | `varint / 100` | Ah |
| `0x980C` | `DriveUnit.ASSIST_MODE_SHORT_NAMES` | `0a <len> <ascii>` je Modus | Liste |

MCSP-ID = untere 16 Bit des CAN-Entry-Tags = App-Rohadresse + `0x8000`
`Battery2` = `Battery` + `0x200`
