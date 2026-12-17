import { decodeLada } from "./lada.ts";
import type { DecodedVin } from "./vin-handler.ts";

// Проверка 9-го символа применяется только для серий ниже. В частности,
// кодам LADA она не нужна. Источники и границы серий в docs/vin-coverage.md.
const digitGroups = [
    "0",
    "1AJ",
    "2BKS",
    "3CLT",
    "4DMU",
    "5ENV",
    "6FW",
    "7GPX",
    "8HY",
    "9RZ",
];
const weights = [8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2];

function checkDigit(vin: string): string {
    let sum = 0;
    for (let i = 0; i < vin.length; i++) {
        sum += digitGroups.findIndex((group) => group.includes(vin[i])) *
            weights[i];
    }
    return "0123456789X"[sum % 11];
}

// Десятый символ даёт год по VIN только в пределах известного поколения.
const codes = [
    {
        brand: "Škoda",
        model: "Kodiaq",
        provider: "skoda_model_code",
        patterns: [
            /^XW8[JKLM][ACDJ]\dNS[0-9X][JKLMN][EHKN]\d{6}$/,
            /^TMB[JKLM][A-HJ-NPR-Z]\dNS[0-9X][HJKLMNPR][5-9]\d{6}$/,
            /^TMB[JKLM][A-HJ-NPR-Z]\dPS[0-9X][RST]T\d{6}$/,
        ],
    },
    {
        brand: "HAVAL",
        model: "Jolion",
        provider: "haval_model_code",
        patterns: [/^XZG[EF]E04A[0-9X][MNPRST]A\d{6}$/],
    },
    {
        // KX11 завода в Сиане. Для российского рынка используем имя из ОТТС.
        brand: "Geely",
        model: "Monjaro",
        provider: "geely_model_code",
        patterns: [/^LB37852D[0-9X][NPRST]S\d{6}$/],
    },
];

export function decodeLocalVin(vin: string): DecodedVin | null {
    const lada = decodeLada(vin);
    if (lada) return lada;
    const series = codes.find(({ patterns }) =>
        patterns.some((pattern) => pattern.test(vin))
    );
    if (!series || vin[8] !== checkDigit(vin)) return null;
    return {
        vin,
        brand: series.brand,
        model: series.model,
        year: 2017 + "HJKLMNPRST".indexOf(vin[9]),
        provider: series.provider,
        specifications: {
            body_type: null,
            fuel_type: null,
            engine_displacement_l: null,
            transmission: null,
        },
    };
}
