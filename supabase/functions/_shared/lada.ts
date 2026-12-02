import type { DecodedVin } from "./vin-handler.ts";

// Шесть позиций модели по заводской маркировке; источники — docs/vin-coverage.md.
const models = new Map([
    ["219040", "Granta"],
    ["219140", "Granta"],
    ["GFK150", "Vesta"],
    ["GFL150", "Vesta"],
]);

export function decodeLada(vin: string): DecodedVin | null {
    // Только проверенное поколение, модельные годы 2022–2027 и цифровой серийный номер.
    const parts = /^XTA([A-Z0-9]{6})([NPRSTV])\d{7}$/.exec(vin);
    if (!parts) return null;
    const model = models.get(parts[1]);
    if (!model) return null;
    return {
        vin,
        brand: "LADA",
        model,
        year: 2022 + "NPRSTV".indexOf(parts[2]),
        provider: "lada_model_code",
        specifications: {
            body_type: null,
            fuel_type: null,
            engine_displacement_l: null,
            transmission: null,
        },
    };
}
