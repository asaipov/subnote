"""Matched FP16 graph for precision.py. Run with onnx 1.23.2 and onnxruntime 1.32.0.
Put the four pinned files in ./fp32. Keep input/output types and sensitive ops in FP32.
Source https://huggingface.co/csukuangfj2/sherpa-onnx-nemotron-speech-streaming-en-0.6b-160ms-2026-04-25/tree/9660703a1289d5b5c0c6470ced80eb52096fc740
"""
# 560 ms source https://huggingface.co/csukuangfj2/sherpa-onnx-nemotron-speech-streaming-en-0.6b-560ms-2026-04-25/tree/d655d5f6c5e6a01525a0c905e548facbb1feba5e
import argparse
import hashlib
import numpy as np,onnx
from pathlib import Path
from onnxruntime.transformers import float16
expected={
    "decoder.onnx": "17614cc0415d49daefd63cd91cb3415af046fa5a487c2049def68f51a667d6fe",
    "encoder.data": "44f65771e1570546f61106b3d0c604a60b398d061476fda8042bb05432601bd4",
    "encoder.onnx": "b46566b6deb00ad97da0c12bd119ee86e2bc89055c60bf8eba1f2dba205a50ef",
    "joiner.onnx": "d4ef2398e4b19cb166c0c12f03cb20333e4d359d63c5fd8cf965c0649c1d0d03"
}
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--chunk',type=int,choices=(160,560),default=160)
chunk=parser.parse_args().chunk
if chunk==560:
    expected["encoder.onnx"]="9af6849f4f4fbd033469998e7c80bf5f1ac5800e230f20f0ca4b7482a524a7e3"
for filename,sha in expected.items():
    with (Path('fp32')/filename).open('rb') as f:
        if hashlib.file_digest(f,'sha256').hexdigest()!=sha:
            raise ValueError(f'Unexpected SHA-256 for {filename}')
out=Path('fp16' if chunk==160 else 'fp16-560');out.mkdir(exist_ok=True)
# Use known dimensions to avoid materializing the >2GB external buffer as a protobuf.
float16.make_value_info_from_tensor=lambda t:onnx.helper.make_tensor_value_info(t.name,t.data_type,list(t.dims))
for name in ['decoder','joiner','encoder']:
    src=Path('fp32')/(name+'.onnx')
    model=onnx.load(src,load_external_data=False)
    m=float16.convert_float_to_float16(model,keep_io_types=True,op_block_list=float16.DEFAULT_OP_BLOCK_LIST+['LayerNormalization','Softmax'])
    if name=='encoder':
        with open('fp32/encoder.data','rb') as fin, (out/'encoder.data').open('wb') as fout:
            for t in m.graph.initializer:
                if not t.data_location:continue
                meta={p.key:p for p in t.external_data}
                assert meta['location'].value=='encoder.data'
                fin.seek(int(meta['offset'].value));data=fin.read(int(meta['length'].value))
                assert len(data)==np.prod(t.dims)*4
                if t.data_type==onnx.TensorProto.FLOAT16:data=np.frombuffer(data,dtype='<f4').astype('<f2').tobytes()
                else: assert t.data_type==onnx.TensorProto.FLOAT
                meta['offset'].value=str(fout.tell());meta['length'].value=str(len(data));fout.write(data)
    onnx.save(m,str(out/src.name))
    print(name,len(m.graph.node),sum(int(np.prod(t.dims)) for t in m.graph.initializer if t.data_type==10),flush=True)
