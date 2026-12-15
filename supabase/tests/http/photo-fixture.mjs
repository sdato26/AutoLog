// Tiny grayscale JPEG, one 8x8 block. Vary width without using any personal photo.
export function sampleJpeg(width = 1) {
    const table = [1, ...Array(15).fill(0), 0];
    return new Uint8Array([
        255, 216,
        255, 219, 0, 67, 0, ...Array(64).fill(1),
        255, 192, 0, 11, 8, 0, 1, 0, width, 1, 1, 17, 0,
        255, 196, 0, 38, 0, ...table, 16, ...table,
        255, 218, 0, 8, 1, 1, 0, 0, 63, 0, 63,
        255, 217,
    ]);
}
