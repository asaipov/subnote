---
license: cc-by-4.0
language:
- en
- ru
base_model: Helsinki-NLP/opus-mt-tc-big-en-zle
pipeline_tag: translation
library_name: ctranslate2
tags:
- translation
- opus-mt-tc
- ctranslate2
- int8
---

# opus-mt-tc-big-en-zle — CTranslate2, int8

English → Russian (and the other East Slavic targets of the original model),
converted to [CTranslate2](https://github.com/OpenNMT/CTranslate2) with int8
weights. This is a format conversion of
[Helsinki-NLP/opus-mt-tc-big-en-zle](https://huggingface.co/Helsinki-NLP/opus-mt-tc-big-en-zle) by the
[Language Technology Research Group at the University of Helsinki](https://github.com/Helsinki-NLP/Opus-MT)
(OPUS-MT, Jörg Tiedemann and colleagues), released 2022-03-13. Nothing was
retrained or fine-tuned. All credit for the model belongs to its authors.

It is the English-to-Russian model the
[NTranscript](https://github.com/Nothing-Software/NTranscript) app downloads
for its offline translation.

## License

[CC-BY 4.0](https://creativecommons.org/licenses/by/4.0/), the license of the
original model. The conversion is shared under the same terms.

## Usage

Each source sentence starts with the target-language token `>>rus<<`
(`>>ukr<<` and `>>bel<<` also work), tokenized with `source.spm`; the output
is decoded with `target.spm`.

```python
import ctranslate2, sentencepiece as spm

translator = ctranslate2.Translator(".", compute_type="int8")
src = spm.SentencePieceProcessor(model_file="source.spm")
tgt = spm.SentencePieceProcessor(model_file="target.spm")

tokens = [">>rus<<"] + src.encode("…", out_type=str) + ["</s>"]
result = translator.translate_batch([tokens], beam_size=2)
print(tgt.decode(result[0].hypotheses[0]))
```

## Conversion

```bash
ct2-transformers-converter --model Helsinki-NLP/opus-mt-tc-big-en-zle \
    --output_dir opus-mt-tc-big-en-zle-int8 --quantization int8 \
    --copy_files source.spm target.spm
```

CTranslate2 4.8.2, transformers 5.17.0. int8 scores the same as float32 on
the test we ran (WMT20 en-ru, first 500 sentences: BLEU 28.0 both), at half
the size and about twice the speed on a CPU.

## Files

| File | Bytes | SHA-256 |
| --- | ---: | --- |
| `config.json` | 233 | `72901fbd8abd89fb5cf4a388f26fc681f5c4c58a1e1a88b30b879f107270e7ee` |
| `model.bin` | 242,630,403 | `fbd24e6fdfa27fb69d4bbce7968eccef693b7a6249ec09733269e96cf2d1a319` |
| `shared_vocabulary.json` | 2,152,164 | `558fb7414f75540fc3e9f272dac90cb85272083014978e5a8f81c7e35ae2a49b` |
| `source.spm` | 802,747 | `3612abfe04bf08344ba91115f0e15e228a7a15a621ea856bfd548097dbaeb43c` |
| `target.spm` | 1,017,004 | `22940e744b3a9fd166a04880938fb61f7dfa8ba4b5d2d3f6371a6c4ba8f3b019` |

## Original evaluation (eng-rus)

| language pair | test set | chr-F | BLEU | #sent | #words |
| --- | --- | --- | --- | --- | --- |
| eng-rus | tatoeba-test-v2021-08-07 | 0.66182 | 45.5 | 19425 | 134296 |
| eng-rus | flores101-devtest | 0.59654 | 32.7 | 1012 | 23295 |
| eng-rus | newstest2012 | 0.62842 | 36.8 | 3003 | 64790 |
| eng-rus | newstest2013 | 0.54627 | 26.9 | 3000 | 58560 |
| eng-rus | newstest2014 | 0.68348 | 43.5 | 3003 | 61603 |
| eng-rus | newstest2015 | 0.62621 | 34.9 | 2818 | 55915 |
| eng-rus | newstest2016 | 0.60595 | 33.1 | 2998 | 62014 |
| eng-rus | newstest2017 | 0.64249 | 37.3 | 3001 | 60253 |
| eng-rus | newstest2018 | 0.61219 | 32.9 | 3000 | 61907 |
| eng-rus | newstest2019 | 0.57902 | 31.8 | 1997 | 48147 |
| eng-rus | newstest2020 | 0.52939 | 25.5 | 2002 | 47083 |
| eng-rus | tico19-test | 0.59314 | 33.7 | 2100 | 55843 |

## Citation

```
@inproceedings{tiedemann-thottingal-2020-opus,
    title = "{OPUS}-{MT} {--} Building open translation services for the World",
    author = {Tiedemann, J{\"o}rg  and Thottingal, Santhosh},
    booktitle = "Proceedings of the 22nd Annual Conference of the European Association for Machine Translation",
    month = nov,
    year = "2020",
    address = "Lisboa, Portugal",
    publisher = "European Association for Machine Translation",
    url = "https://aclanthology.org/2020.eamt-1.61",
    pages = "479--480",
}

@inproceedings{tiedemann-2020-tatoeba,
    title = "The Tatoeba Translation Challenge {--} Realistic Data Sets for Low Resource and Multilingual {MT}",
    author = {Tiedemann, J{\"o}rg},
    booktitle = "Proceedings of the Fifth Conference on Machine Translation",
    month = nov,
    year = "2020",
    address = "Online",
    publisher = "Association for Computational Linguistics",
    url = "https://aclanthology.org/2020.wmt-1.139",
    pages = "1174--1182",
}
```

## Acknowledgements (from the original model card)

The original work is supported by the European Language Grid as pilot
project 2866, by the FoTran project, funded by the European Research Council
(ERC) under the European Union’s Horizon 2020 research and innovation
programme (grant agreement No 771113), and the MeMAD project, funded by the
European Union’s Horizon 2020 Research and Innovation Programme under grant
agreement No 780069, with computational resources provided by CSC — IT
Center for Science, Finland.
