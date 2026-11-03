// Versioned, disposable engine cache. Raw list validation remains the fallback.
use super::{Compiled, Metadata};
use adblock::Engine;
use serde::{Deserialize, Serialize};
use std::{fs::File, io::{BufReader, BufWriter, Read, Write}, path::Path};

const MAGIC: &[u8; 8] = b"VBFC\0\x01\0\0";
const MAX_FILE: u64 = 512 * 1024 * 1024;
const MAX_ENGINE: usize = 128 * 1024 * 1024;
#[derive(Serialize, Deserialize)]
struct Header { sources: Vec<String>, metadata: Metadata, generic: bool }

fn write_blob(output: &mut impl Write, bytes: &[u8]) -> Result<(), String> {
    if bytes.len() > MAX_ENGINE { return Err("Compiled engine cache exceeds limit".into()); }
    output.write_all(&(bytes.len() as u64).to_le_bytes()).map_err(|e| e.to_string())?;
    output.write_all(bytes).map_err(|e| e.to_string())
}
fn read_blob(input: &mut impl Read, max: usize) -> Result<Vec<u8>, String> {
    let mut size = [0u8; 8]; input.read_exact(&mut size).map_err(|e| e.to_string())?;
    let size = u64::from_le_bytes(size);
    if size > max as u64 { return Err("Invalid compiled engine length".into()); }
    let mut bytes = vec![0; size as usize];
    input.read_exact(&mut bytes).map_err(|e| e.to_string())?;
    Ok(bytes)
}
fn read_engine(input: &mut impl Read) -> Result<Engine, String> {
    let bytes = read_blob(input, MAX_ENGINE)?;
    let mut engine = Engine::default();
    engine.deserialize(&bytes).map_err(|e| format!("Invalid engine cache: {e:?}"))?;
    Ok(engine)
}
impl Compiled {
    pub fn save_cache(&self, path: &Path) -> Result<(), String> {
        if !self.fully_compiled || !self.metadata.can_activate { return Err("Unsafe snapshot cannot be cached".into()); }
        let file = File::create(path).map_err(|e| e.to_string())?;
        let mut output = BufWriter::new(file);
        output.write_all(MAGIC).map_err(|e| e.to_string())?;
        // The header is small metadata, not source text or a matching-request cache.
        let header = serde_json::json!({"sources": self.sources, "metadata": self.metadata, "generic": self.generic_documents.is_some()});
        write_blob(&mut output, &serde_json::to_vec(&header).map_err(|e| e.to_string())?)?;
        write_blob(&mut output, &self.engine.serialize())?;
        write_blob(&mut output, &self.documents.serialize())?;
        if let (Some(generic), Some(scoped)) = (&self.generic_documents, &self.scoped) {
            write_blob(&mut output, &generic.serialize())?;
            write_blob(&mut output, &scoped.serialize())?;
        }
        output.flush().map_err(|e| e.to_string())?;
        output.get_ref().sync_all().map_err(|e| e.to_string())
    }
    pub fn load_cache(path: &Path) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| e.to_string())?;
        if file.metadata().map_err(|e| e.to_string())?.len() > MAX_FILE { return Err("Compiled cache exceeds limit".into()); }
        let mut input = BufReader::new(file);
        let mut magic = [0; 8]; input.read_exact(&mut magic).map_err(|e| e.to_string())?;
        if &magic != MAGIC { return Err("Unknown compiled cache version".into()); }
        let header: Header = serde_json::from_slice(&read_blob(&mut input, 2 * 1024 * 1024)?).map_err(|e| e.to_string())?;
        if !header.metadata.can_activate || header.sources.len() > 40 || header.metadata.accepted_rules > 1_000_000 {
            return Err("Invalid compiled cache metadata".into());
        }
        let engine = read_engine(&mut input)?;
        let documents = read_engine(&mut input)?;
        let (generic_documents, scoped) = if header.generic { (Some(read_engine(&mut input)?), Some(read_engine(&mut input)?)) } else { (None, None) };
        let mut trailing = [0];
        if input.read(&mut trailing).map_err(|e| e.to_string())? != 0 { return Err("Trailing compiled data".into()); }
        Ok(Compiled { fully_compiled: true, engine, documents, generic_documents, scoped, sources: header.sources, metadata: header.metadata })
    }
}
