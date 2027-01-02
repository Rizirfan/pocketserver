/// Pure-Rust QR Code generator (Byte mode, ECC Level M, Versions 1..15)
/// Replaces ZXing (~600 KB DEX) so QR pairing runs natively in Rust.

struct VersionSpec {
    total_codewords: usize,
    ec_per_block: usize,
    g1_blocks: usize,
    g1_data: usize,
    g2_blocks: usize,
    g2_data: usize,
    alignment: &'static [usize],
}

// Versions 1..=15, Error Correction Level M (15% recovery, clean scan density).
const VERSIONS_M: [VersionSpec; 15] = [
    VersionSpec { total_codewords: 26,  ec_per_block: 10, g1_blocks: 1, g1_data: 16, g2_blocks: 0, g2_data: 0, alignment: &[] },
    VersionSpec { total_codewords: 44,  ec_per_block: 16, g1_blocks: 1, g1_data: 28, g2_blocks: 0, g2_data: 0, alignment: &[6, 18] },
    VersionSpec { total_codewords: 70,  ec_per_block: 26, g1_blocks: 1, g1_data: 44, g2_blocks: 0, g2_data: 0, alignment: &[6, 22] },
    VersionSpec { total_codewords: 100, ec_per_block: 18, g1_blocks: 2, g1_data: 32, g2_blocks: 0, g2_data: 0, alignment: &[6, 26] },
    VersionSpec { total_codewords: 134, ec_per_block: 24, g1_blocks: 2, g1_data: 43, g2_blocks: 0, g2_data: 0, alignment: &[6, 30] },
    VersionSpec { total_codewords: 172, ec_per_block: 16, g1_blocks: 4, g1_data: 27, g2_blocks: 0, g2_data: 0, alignment: &[6, 34] },
    VersionSpec { total_codewords: 196, ec_per_block: 18, g1_blocks: 4, g1_data: 31, g2_blocks: 0, g2_data: 0, alignment: &[6, 22, 38] },
    VersionSpec { total_codewords: 242, ec_per_block: 22, g1_blocks: 2, g1_data: 38, g2_blocks: 2, g2_data: 39, alignment: &[6, 24, 42] },
    VersionSpec { total_codewords: 292, ec_per_block: 22, g1_blocks: 3, g1_data: 36, g2_blocks: 2, g2_data: 37, alignment: &[6, 26, 46] },
    VersionSpec { total_codewords: 346, ec_per_block: 26, g1_blocks: 4, g1_data: 43, g2_blocks: 1, g2_data: 44, alignment: &[6, 28, 50] },
    VersionSpec { total_codewords: 404, ec_per_block: 30, g1_blocks: 1, g1_data: 50, g2_blocks: 4, g2_data: 51, alignment: &[6, 30, 54] },
    VersionSpec { total_codewords: 466, ec_per_block: 22, g1_blocks: 6, g1_data: 36, g2_blocks: 2, g2_data: 37, alignment: &[6, 32, 58] },
    VersionSpec { total_codewords: 532, ec_per_block: 22, g1_blocks: 8, g1_data: 37, g2_blocks: 1, g2_data: 38, alignment: &[6, 34, 62] },
    VersionSpec { total_codewords: 581, ec_per_block: 24, g1_blocks: 4, g1_data: 40, g2_blocks: 5, g2_data: 41, alignment: &[6, 26, 46, 66] },
    VersionSpec { total_codewords: 655, ec_per_block: 24, g1_blocks: 5, g1_data: 41, g2_blocks: 5, g2_data: 42, alignment: &[6, 26, 48, 70] },
];

fn gf_mul(mut x: u8, mut y: u8) -> u8 {
    let mut r = 0u8;
    for _ in 0..8 {
        if (y & 1) != 0 {
            r ^= x;
        }
        let hi = x & 0x80;
        x <<= 1;
        if hi != 0 {
            x ^= 0x1d;
        }
        y >>= 1;
    }
    r
}

fn rs_divisor(degree: usize) -> Vec<u8> {
    let mut result = vec![0u8; degree];
    result[degree - 1] = 1;
    let mut root = 1u8;
    for _ in 0..degree {
        for j in 0..degree {
            result[j] = gf_mul(result[j], root);
            if j + 1 < degree {
                result[j] ^= result[j + 1];
            }
        }
        root = gf_mul(root, 0x02);
    }
    result
}

fn rs_remainder(data: &[u8], divisor: &[u8]) -> Vec<u8> {
    let mut result = vec![0u8; divisor.len()];
    for &b in data {
        let factor = b ^ result[0];
        result.rotate_left(1);
        *result.last_mut().unwrap() = 0;
        for (r, &d) in result.iter_mut().zip(divisor.iter()) {
            *r ^= gf_mul(d, factor);
        }
    }
    result
}

fn append_bits(buf: &mut Vec<u8>, bit_len: &mut usize, val: u32, len: usize) {
    for i in (0..len).rev() {
        let bit = ((val >> i) & 1) as u8;
        if *bit_len % 8 == 0 {
            buf.push(0);
        }
        if bit != 0 {
            let idx = *bit_len / 8;
            buf[idx] |= 1 << (7 - (*bit_len % 8));
        }
        *bit_len += 1;
    }
}

fn encode_data(bytes: &[u8]) -> Option<(usize, Vec<u8>)> {
    let (ver, spec) = VERSIONS_M.iter().enumerate().find(|(idx, s)| {
        let v = idx + 1;
        let cc_bits = if v <= 9 { 8 } else { 16 };
        let cap_bytes = s.g1_blocks * s.g1_data + s.g2_blocks * s.g2_data;
        let needed_bits = 4 + cc_bits + bytes.len() * 8;
        needed_bits <= cap_bytes * 8
    })?;
    let version = ver + 1;
    let total_data = spec.g1_blocks * spec.g1_data + spec.g2_blocks * spec.g2_data;

    let mut bits = Vec::with_capacity(total_data);
    let mut bit_len = 0usize;
    append_bits(&mut bits, &mut bit_len, 0b0100, 4); // Byte mode
    let cc_bits = if version <= 9 { 8 } else { 16 };
    append_bits(&mut bits, &mut bit_len, bytes.len() as u32, cc_bits);
    for &b in bytes {
        append_bits(&mut bits, &mut bit_len, b as u32, 8);
    }
    let terminator = (total_data * 8).saturating_sub(bit_len).min(4);
    append_bits(&mut bits, &mut bit_len, 0, terminator);
    while bit_len % 8 != 0 {
        append_bits(&mut bits, &mut bit_len, 0, 1);
    }
    let mut pad_toggle = false;
    while bits.len() < total_data {
        bits.push(if pad_toggle { 0x11 } else { 0xec });
        pad_toggle = !pad_toggle;
    }

    // Split into blocks + compute Reed-Solomon ECC
    let div = rs_divisor(spec.ec_per_block);
    let mut data_blocks: Vec<Vec<u8>> = Vec::new();
    let mut ec_blocks: Vec<Vec<u8>> = Vec::new();
    let mut offset = 0usize;
    for _ in 0..spec.g1_blocks {
        let block = bits[offset..offset + spec.g1_data].to_vec();
        offset += spec.g1_data;
        ec_blocks.push(rs_remainder(&block, &div));
        data_blocks.push(block);
    }
    for _ in 0..spec.g2_blocks {
        let block = bits[offset..offset + spec.g2_data].to_vec();
        offset += spec.g2_data;
        ec_blocks.push(rs_remainder(&block, &div));
        data_blocks.push(block);
    }

    // Interleave data codewords, then EC codewords
    let mut codewords = Vec::with_capacity(spec.total_codewords);
    let max_data = spec.g1_data.max(spec.g2_data);
    for i in 0..max_data {
        for blk in &data_blocks {
            if i < blk.len() {
                codewords.push(blk[i]);
            }
        }
    }
    for i in 0..spec.ec_per_block {
        for blk in &ec_blocks {
            codewords.push(blk[i]);
        }
    }
    Some((version, codewords))
}

struct QrMatrix {
    size: usize,
    modules: Vec<bool>,
    is_func: Vec<bool>,
}

impl QrMatrix {
    fn new(version: usize) -> Self {
        let size = version * 4 + 17;
        Self {
            size,
            modules: vec![false; size * size],
            is_func: vec![false; size * size],
        }
    }

    #[inline]
    fn idx(&self, x: usize, y: usize) -> usize {
        y * self.size + x
    }

    fn set_func(&mut self, x: usize, y: usize, val: bool) {
        let i = self.idx(x, y);
        self.modules[i] = val;
        self.is_func[i] = true;
    }

    fn get(&self, x: usize, y: usize) -> bool {
        self.modules[self.idx(x, y)]
    }

    fn draw_finder(&mut self, cx: usize, cy: usize) {
        for dy in -4isize..=4 {
            for dx in -4isize..=4 {
                let x = cx as isize + dx;
                let y = cy as isize + dy;
                if x < 0 || y < 0 || x >= self.size as isize || y >= self.size as isize {
                    continue;
                }
                let dist = dx.abs().max(dy.abs());
                let dark = dist != 2 && dist != 4;
                self.set_func(x as usize, y as usize, dark);
            }
        }
    }

    fn draw_alignment(&mut self, cx: usize, cy: usize) {
        for dy in -2isize..=2 {
            for dx in -2isize..=2 {
                let dist = dx.abs().max(dy.abs());
                self.set_func((cx as isize + dx) as usize, (cy as isize + dy) as usize, dist != 1);
            }
        }
    }

    fn draw_function_patterns(&mut self, version: usize, alignment: &[usize]) {
        let s = self.size;
        for i in 0..s {
            let dark = i % 2 == 0;
            self.set_func(6, i, dark);
            self.set_func(i, 6, dark);
        }
        self.draw_finder(3, 3);
        self.draw_finder(s - 4, 3);
        self.draw_finder(3, s - 4);

        let n = alignment.len();
        for (i, &ax) in alignment.iter().enumerate() {
            for (j, &ay) in alignment.iter().enumerate() {
                if (i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0) {
                    continue;
                }
                self.draw_alignment(ax, ay);
            }
        }

        // Format info placeholders + dark module
        for i in 0..=8 {
            if i != 6 {
                self.set_func(8, i, false);
                self.set_func(i, 8, false);
            }
        }
        for i in 0..8 {
            self.set_func(s - 1 - i, 8, false);
            self.set_func(8, s - 1 - i, false);
        }
        self.set_func(8, s - 8, true);

        if version >= 7 {
            let mut rem = version as u32;
            for _ in 0..12 {
                rem = (rem << 1) ^ ((rem >> 11) * 0x1F25);
            }
            let bits = ((version as u32) << 12) | rem;
            for i in 0..18 {
                let dark = ((bits >> i) & 1) != 0;
                let a = s - 11 + (i % 3);
                let b = i / 3;
                self.set_func(a, b, dark);
                self.set_func(b, a, dark);
            }
        }
    }

    fn draw_codewords(&mut self, codewords: &[u8]) {
        let s = self.size as isize;
        let total_bits = codewords.len() * 8;
        let mut bit_idx = 0usize;
        let mut right = s - 1;
        while right >= 1 {
            if right == 6 {
                right = 5;
            }
            for vert in 0..s {
                for j in 0..2 {
                    let x = (right - j) as usize;
                    let upward = ((right + 1) & 2) == 0;
                    let y = (if upward { s - 1 - vert } else { vert }) as usize;
                    let idx = self.idx(x, y);
                    if !self.is_func[idx] && bit_idx < total_bits {
                        let dark = ((codewords[bit_idx >> 3] >> (7 - (bit_idx & 7))) & 1) != 0;
                        self.modules[idx] = dark;
                        bit_idx += 1;
                    }
                }
            }
            right -= 2;
        }
    }

    fn apply_mask(&mut self, mask: usize) {
        for y in 0..self.size {
            for x in 0..self.size {
                let idx = self.idx(x, y);
                if self.is_func[idx] {
                    continue;
                }
                let inv = match mask {
                    0 => (x + y) % 2 == 0,
                    1 => y % 2 == 0,
                    2 => x % 3 == 0,
                    3 => (x + y) % 3 == 0,
                    4 => ((x / 3) + (y / 2)) % 2 == 0,
                    5 => ((x * y) % 2 + (x * y) % 3) == 0,
                    6 => (((x * y) % 2 + (x * y) % 3) % 2) == 0,
                    _ => (((x + y) % 2 + (x * y) % 3) % 2) == 0,
                };
                if inv {
                    self.modules[idx] = !self.modules[idx];
                }
            }
        }
    }

    fn draw_format_bits(&mut self, mask: usize) {
        // Level M = 0b00
        let data = mask as u32; // (0 << 3) | mask
        let mut rem = data;
        for _ in 0..10 {
            rem = (rem << 1) ^ ((rem >> 9) * 0x537);
        }
        let bits = ((data << 10) | rem) ^ 0x5412;
        let s = self.size;
        for i in 0..=5 {
            self.set_func(8, i, ((bits >> i) & 1) != 0);
        }
        self.set_func(8, 7, ((bits >> 6) & 1) != 0);
        self.set_func(8, 8, ((bits >> 7) & 1) != 0);
        self.set_func(7, 8, ((bits >> 8) & 1) != 0);
        for i in 9..15 {
            self.set_func(14 - i, 8, ((bits >> i) & 1) != 0);
        }
        for i in 0..8 {
            self.set_func(s - 1 - i, 8, ((bits >> i) & 1) != 0);
        }
        for i in 8..15 {
            self.set_func(8, s - 15 + i, ((bits >> i) & 1) != 0);
        }
        self.set_func(8, s - 8, true);
    }

    fn penalty_score(&self) -> usize {
        let s = self.size;
        let mut score = 0usize;
        // Rule 1: adjacent modules in row/col
        for y in 0..s {
            let mut run_color = false;
            let mut run_len = 0usize;
            for x in 0..s {
                let c = self.get(x, y);
                if c == run_color {
                    run_len += 1;
                    if run_len == 5 {
                        score += 3;
                    } else if run_len > 5 {
                        score += 1;
                    }
                } else {
                    run_color = c;
                    run_len = 1;
                }
            }
        }
        for x in 0..s {
            let mut run_color = false;
            let mut run_len = 0usize;
            for y in 0..s {
                let c = self.get(x, y);
                if c == run_color {
                    run_len += 1;
                    if run_len == 5 {
                        score += 3;
                    } else if run_len > 5 {
                        score += 1;
                    }
                } else {
                    run_color = c;
                    run_len = 1;
                }
            }
        }
        // Rule 2: 2x2 blocks
        for y in 0..(s - 1) {
            for x in 0..(s - 1) {
                let c = self.get(x, y);
                if c == self.get(x + 1, y) && c == self.get(x, y + 1) && c == self.get(x + 1, y + 1) {
                    score += 3;
                }
            }
        }
        // Rule 4: dark ratio
        let dark = self.modules.iter().filter(|&&b| b).count();
        let total = s * s;
        let k = ((dark * 20).abs_diff(total * 10)) / total;
        score += k * 10;
        score
    }
}

pub fn encode_qr_matrix(content: &str) -> Option<(usize, Vec<bool>)> {
    let (version, codewords) = encode_data(content.as_bytes())?;
    let spec = &VERSIONS_M[version - 1];
    let mut base = QrMatrix::new(version);
    base.draw_function_patterns(version, spec.alignment);
    base.draw_codewords(&codewords);

    let mut best_mask = 0usize;
    let mut best_score = usize::MAX;
    for mask in 0..8 {
        base.apply_mask(mask);
        base.draw_format_bits(mask);
        let sc = base.penalty_score();
        if sc < best_score {
            best_score = sc;
            best_mask = mask;
        }
        base.apply_mask(mask); // revert
    }
    base.apply_mask(best_mask);
    base.draw_format_bits(best_mask);
    Some((base.size, base.modules))
}

pub fn render_qr_argb(content: &str, size_px: usize) -> Vec<i32> {
    let size_px = size_px.max(64);
    let mut pixels = vec![0xFFFFFFFFu32 as i32; size_px * size_px];
    let Some((mod_size, modules)) = encode_qr_matrix(content) else {
        return pixels;
    };
    let quiet = 4usize;
    let total_mods = mod_size + quiet * 2;
    let scale = (size_px / total_mods).max(1);
    let drawn = total_mods * scale;
    let pad = (size_px.saturating_sub(drawn)) / 2;

    for py in 0..size_px {
        if py < pad || py >= pad + drawn {
            continue;
        }
        let my = (py - pad) / scale;
        if my < quiet || my >= quiet + mod_size {
            continue;
        }
        let row = my - quiet;
        for px in 0..size_px {
            if px < pad || px >= pad + drawn {
                continue;
            }
            let mx = (px - pad) / scale;
            if mx < quiet || mx >= quiet + mod_size {
                continue;
            }
            let col = mx - quiet;
            if modules[row * mod_size + col] {
                pixels[py * size_px + px] = 0xFF000000u32 as i32;
            }
        }
    }
    pixels
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_qr_pairing_payload() {
        let payload = r#"{"v":1,"server_url":"http://192.168.1.50:8443","pairing_code":"abc12345","expires_at":"2027-01-01T00:00:00Z","username":"owner"}"#;
        let (dim, mods) = encode_qr_matrix(payload).expect("QR should encode");
        assert!(dim >= 29);
        assert_eq!(mods.len(), dim * dim);
        let px = render_qr_argb(payload, 520);
        assert_eq!(px.len(), 520 * 520);
        assert!(px.contains(&(0xFF000000u32 as i32)));
        assert!(px.contains(&(0xFFFFFFFFu32 as i32)));
    }
}
