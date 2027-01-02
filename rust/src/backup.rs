use flate2::write::DeflateEncoder;
use flate2::Compression;
use std::fs::File;
use std::io::{self, Read, Write};

fn crc32(data: &[u8]) -> u32 {
    let mut crc = 0xFFFF_FFFFu32;
    for &b in data {
        crc ^= b as u32;
        for _ in 0..8 {
            let mask = (crc & 1).wrapping_neg();
            crc = (crc >> 1) ^ (0xEDB8_8320 & mask);
        }
    }
    !crc
}

struct ZipEntryMeta {
    name: Vec<u8>,
    crc: u32,
    comp_size: u32,
    uncomp_size: u32,
    local_offset: u32,
    method: u16,
}

pub struct ZipBuilder<W: Write> {
    out: W,
    offset: u32,
    entries: Vec<ZipEntryMeta>,
}

impl<W: Write> ZipBuilder<W> {
    pub fn new(out: W) -> Self {
        Self {
            out,
            offset: 0,
            entries: Vec::new(),
        }
    }

    pub fn add_bytes(&mut self, name: &str, data: &[u8]) -> io::Result<()> {
        let crc = crc32(data);
        let uncomp_size = data.len() as u32;
        let mut encoder = DeflateEncoder::new(Vec::new(), Compression::default());
        encoder.write_all(data)?;
        let compressed = encoder.finish()?;

        let (method, payload): (u16, &[u8]) = if compressed.len() < data.len() {
            (8, &compressed)
        } else {
            (0, data)
        };
        let comp_size = payload.len() as u32;
        let name_bytes = name.as_bytes();
        let local_offset = self.offset;

        // Local file header (30 bytes + name)
        self.write_u32(0x0403_4B50)?;
        self.write_u16(20)?; // version needed
        self.write_u16(0x0800)?; // UTF-8
        self.write_u16(method)?;
        self.write_u16(0)?; // mod time
        self.write_u16(0)?; // mod date
        self.write_u32(crc)?;
        self.write_u32(comp_size)?;
        self.write_u32(uncomp_size)?;
        self.write_u16(name_bytes.len() as u16)?;
        self.write_u16(0)?; // extra len
        self.out.write_all(name_bytes)?;
        self.out.write_all(payload)?;
        self.offset += 30 + name_bytes.len() as u32 + comp_size;

        self.entries.push(ZipEntryMeta {
            name: name_bytes.to_vec(),
            crc,
            comp_size,
            uncomp_size,
            local_offset,
            method,
        });
        Ok(())
    }

    pub fn add_file(&mut self, name: &str, file: &mut File) -> io::Result<()> {
        let mut buf = Vec::new();
        file.read_to_end(&mut buf)?;
        self.add_bytes(name, &buf)
    }

    pub fn finish(mut self) -> io::Result<()> {
        let cd_offset = self.offset;
        let mut cd_size = 0u32;
        let entries = std::mem::take(&mut self.entries);
        for e in &entries {
            self.write_u32(0x0201_4B50)?;
            self.write_u16(20)?; // version made by
            self.write_u16(20)?; // version needed
            self.write_u16(0x0800)?; // UTF-8
            self.write_u16(e.method)?;
            self.write_u16(0)?;
            self.write_u16(0)?;
            self.write_u32(e.crc)?;
            self.write_u32(e.comp_size)?;
            self.write_u32(e.uncomp_size)?;
            self.write_u16(e.name.len() as u16)?;
            self.write_u16(0)?;
            self.write_u16(0)?;
            self.write_u16(0)?;
            self.write_u16(0)?;
            self.write_u32(0)?;
            self.write_u32(e.local_offset)?;
            self.out.write_all(&e.name)?;
            cd_size += 46 + e.name.len() as u32;
        }
        // End of central directory
        self.write_u32(0x0605_4B50)?;
        self.write_u16(0)?;
        self.write_u16(0)?;
        self.write_u16(self.entries.len() as u16)?;
        self.write_u16(self.entries.len() as u16)?;
        self.write_u32(cd_size)?;
        self.write_u32(cd_offset)?;
        self.write_u16(0)?;
        self.out.flush()
    }

    fn write_u16(&mut self, v: u16) -> io::Result<()> {
        self.out.write_all(&v.to_le_bytes())
    }

    fn write_u32(&mut self, v: u32) -> io::Result<()> {
        self.out.write_all(&v.to_le_bytes())
    }
}
